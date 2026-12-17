package com.prosedesk.app.core;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Model Context Protocol client. It supports Streamable HTTP and the legacy HTTP+SSE transport.
 * Android has no browser CORS rules, so most MCP servers work without a relay.
 */
public final class McpClient {
  private McpClient() {}

  public static final String PROTOCOL_VERSION = "2025-06-18";
  public static final String LEGACY_PROTOCOL_VERSION = "2024-11-05";
  public static final String CLIENT_NAME = "pro-se-desk";
  public static final String CLIENT_VERSION = "1.0.0";
  private static final AtomicInteger NEXT_ID = new AtomicInteger(1);

  public static final class Preset {
    public final String name;
    public final String url;
    public final String note;

    Preset(String name, String url, String note) {
      this.name = name;
      this.url = url;
      this.note = note;
    }
  }

  public static final Preset[] PRESETS = new Preset[] {
    new Preset(
        "DeepWiki (GitHub repo docs)",
        "https://mcp.deepwiki.com/mcp",
        "Answers questions about public GitHub repositories. No key needed."),
    new Preset(
        "GitMCP (any repo docs)",
        "https://gitmcp.io/docs",
        "Documentation search for a GitHub repository. No key needed."),
    new Preset(
        "Context7 (library docs)",
        "https://mcp.context7.com/mcp",
        "Library documentation lookup. No key needed for basic use."),
    new Preset(
        "Custom server",
        "",
        "Any Streamable HTTP or legacy HTTP+SSE MCP server. Add headers if the server needs a key.")
  };

  public static class ConnectResult {
    public List<ToolDef> tools = new ArrayList<ToolDef>();
    public String protocolVersion = "";
    public String sessionId = "";
    public String transport = "http";
    public String serverName = "";
  }

  static final class RpcResult {
    Map<String, Object> json;
    String sessionId;

    RpcResult(Map<String, Object> json, String sessionId) {
      this.json = json;
      this.sessionId = sessionId;
    }
  }

  private static final class HttpSession {
    String sessionId;
    String protocolVersion;
    String serverName;
  }

  public static McpServer validate(McpServer raw) throws ApiException {
    if (raw == null) throw new ApiException(0, "No MCP server selected.");
    McpServer s = raw.copy();
    s.name = s.name == null ? "" : s.name.trim();
    s.url = s.url == null ? "" : s.url.trim();
    s.proxyUrl = s.proxyUrl == null ? "" : s.proxyUrl.trim();
    if (s.transport == null || s.transport.trim().isEmpty()) s.transport = "auto";
    if (s.name.isEmpty()) s.name = "MCP server";
    if (s.url.isEmpty()) throw new ApiException(0, "Add an MCP server URL first.");
    if (!s.url.startsWith("http://") && !s.url.startsWith("https://")) {
      throw new ApiException(0, "The MCP server URL must start with http:// or https://");
    }
    return s;
  }

  static String target(McpServer server, String url) {
    String relay = server.proxyUrl == null ? "" : server.proxyUrl.trim();
    if (relay.isEmpty()) return url;
    String encoded;
    try {
      encoded = URLEncoder.encode(url, "UTF-8");
    } catch (Exception e) {
      encoded = url;
    }
    if (relay.contains("{url}")) return relay.replace("{url}", encoded);
    return relay + (relay.contains("?") ? "&" : "?") + "url=" + encoded;
  }

  static Map<String, String> baseHeaders(McpServer server) {
    Map<String, String> h = new LinkedHashMap<String, String>();
    if (server.headers != null) {
      for (Map.Entry<String, String> e : server.headers.entrySet()) {
        if (e.getKey() != null && !e.getKey().trim().isEmpty() && e.getValue() != null) {
          h.put(e.getKey().trim(), e.getValue());
        }
      }
    }
    return h;
  }

  private static Map<String, String> postHeaders(McpServer server, String sessionId, String protocolVersion) {
    Map<String, String> h = new LinkedHashMap<String, String>();
    h.put("Content-Type", "application/json");
    h.put("Accept", "application/json, text/event-stream");
    h.put("User-Agent", ChatClient.USER_AGENT);
    h.put("Accept-Encoding", "identity");
    h.putAll(baseHeaders(server));
    if (sessionId != null && !sessionId.isEmpty()) h.put("mcp-session-id", sessionId);
    // The protocol header is only defined for 2025-06-18 and later. Older servers may reject it.
    if (protocolVersion != null && protocolVersion.compareTo(PROTOCOL_VERSION) >= 0) {
      h.put("MCP-Protocol-Version", protocolVersion);
    }
    return h;
  }

  static ApiException netError(McpServer server, String url, IOException e, CancelToken token) {
    ApiException base = HttpUtil.mapNetworkError(url, e, token);
    if (base.cancelled) return base;
    return new ApiException(0, "Cannot reach " + server.name + ": " + base.getMessage());
  }

  static HttpURLConnection openConnection(
      McpServer server,
      String url,
      Map<String, String> headers,
      String method,
      int connectMs,
      int readMs,
      CancelToken token)
      throws ApiException {
    if (token != null && token.isCancelled()) throw ApiException.cancelled();
    HttpURLConnection conn = null;
    try {
      conn = (HttpURLConnection) new URL(url).openConnection();
      conn.setRequestMethod(method);
      conn.setConnectTimeout(connectMs);
      conn.setReadTimeout(readMs);
      conn.setInstanceFollowRedirects(true);
      conn.setUseCaches(false);
      for (Map.Entry<String, String> e : headers.entrySet()) conn.setRequestProperty(e.getKey(), e.getValue());
      if (token != null) token.attach(conn);
      return conn;
    } catch (IOException e) {
      if (conn != null) {
        try { conn.disconnect(); } catch (Exception ignored) {}
      }
      throw netError(server, url, e, token);
    }
  }

  private static String readErrorBody(HttpURLConnection conn) {
    try {
      InputStream es = conn.getErrorStream();
      if (es == null) return "";
      String body = HttpUtil.readAll(es);
      return body == null ? "" : body.trim();
    } catch (Exception e) {
      return "";
    }
  }

  static String httpError(int code, String body) {
    String msg = ChatClient.extractErrorMessage(body);
    if (msg.isEmpty()) msg = body == null ? "" : body.trim();
    if (msg.length() > 260) msg = msg.substring(0, 260) + "…";
    return "MCP HTTP " + code + ": " + (msg.isEmpty() ? "The server refused the request." : msg);
  }

  static Map<String, Object> requestMap(String method, Map<String, Object> params) {
    Map<String, Object> m = new LinkedHashMap<String, Object>();
    m.put("jsonrpc", "2.0");
    m.put("id", Integer.valueOf(NEXT_ID.getAndIncrement()));
    m.put("method", method);
    m.put("params", params == null ? new LinkedHashMap<String, Object>() : params);
    return m;
  }

  static Map<String, Object> notificationMap(String method, Map<String, Object> params) {
    Map<String, Object> m = new LinkedHashMap<String, Object>();
    m.put("jsonrpc", "2.0");
    m.put("method", method);
    if (params != null) m.put("params", params);
    return m;
  }

  static Map<String, Object> initParams(String protocolVersion) {
    Map<String, Object> clientInfo = new LinkedHashMap<String, Object>();
    clientInfo.put("name", CLIENT_NAME);
    clientInfo.put("version", CLIENT_VERSION);
    Map<String, Object> params = new LinkedHashMap<String, Object>();
    params.put("protocolVersion", protocolVersion);
    params.put("capabilities", new LinkedHashMap<String, Object>());
    params.put("clientInfo", clientInfo);
    return params;
  }

  static void checkRpcError(Map<String, Object> reply, String what) throws ApiException {
    if (reply == null) throw new ApiException(0, "The MCP server returned no reply to " + what + ".");
    Object err = reply.get("error");
    if (err != null) {
      String msg = "";
      if (err instanceof Map) {
        Map<String, Object> e = Json.obj(err);
        msg = Json.str(e, "message");
        String data = Json.str(e, "data");
        if (!data.isEmpty()) msg += (msg.isEmpty() ? "" : " ") + data;
      } else {
        msg = String.valueOf(err);
      }
      throw new ApiException(0, "MCP " + what + " failed: " + (msg.isEmpty() ? "unknown error" : msg));
    }
  }

  private static Map<String, Object> parsePayload(String raw, int wantId) {
    String text = raw == null ? "" : raw.trim();
    if (text.isEmpty()) return null;
    if (text.startsWith("{") || text.startsWith("[")) {
      try {
        Object parsed = Json.parse(text);
        if (parsed instanceof Map) return Json.obj(parsed);
        if (parsed instanceof List) {
          Map<String, Object> last = null;
          for (Object item : Json.arr(parsed)) {
            Map<String, Object> m = Json.obj(item);
            if (Json.integer(m, "id", Integer.MIN_VALUE) == wantId) return m;
            if (m.containsKey("result") || m.containsKey("error")) last = m;
          }
          return last;
        }
      } catch (Exception ignored) {
        // Fall through to SSE frames.
      }
    }
    return pickSseMessage(text, wantId);
  }

  private static Map<String, Object> pickSseMessage(String raw, int wantId) {
    Map<String, Object> last = null;
    String[] frames = raw.split("\\r?\\n\\r?\\n");
    for (String frame : frames) {
      StringBuilder data = new StringBuilder();
      String[] lines = frame.split("\\r?\\n");
      for (String line : lines) {
        if (line.startsWith("data:")) {
          String d = line.substring(5);
          if (d.startsWith(" ")) d = d.substring(1);
          if (data.length() > 0) data.append('\n');
          data.append(d);
        }
      }
      String payload = data.toString().trim();
      if (payload.isEmpty() || payload.equals("[DONE]")) continue;
      try {
        Object parsed = Json.parse(payload);
        if (parsed instanceof Map) {
          Map<String, Object> m = Json.obj(parsed);
          if (Json.integer(m, "id", Integer.MIN_VALUE) == wantId) return m;
          if (m.containsKey("result") || m.containsKey("error")) last = m;
        }
      } catch (Exception ignored) {
        // Keep-alive or malformed frame.
      }
    }
    return last;
  }

  private static Map<String, Object> readSseReply(InputStream is, int wantId, CancelToken token) throws IOException, ApiException {
    BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
    StringBuilder data = new StringBuilder();
    Map<String, Object> found = null;
    Map<String, Object> last = null;
    try {
      String line;
      while (found == null) {
        if (token != null && token.isCancelled()) throw ApiException.cancelled();
        line = br.readLine();
        if (line == null) {
          if (data.length() > 0) {
            String payload = data.toString().trim();
            data.setLength(0);
            Object parsed = tryParse(payload);
            if (parsed instanceof List) {
              for (Object item : Json.arr(parsed)) {
                Map<String, Object> m = Json.obj(item);
                if (Json.integer(m, "id", Integer.MIN_VALUE) == wantId) found = m;
                if (m.containsKey("result") || m.containsKey("error")) last = m;
              }
            } else if (parsed instanceof Map) {
              Map<String, Object> m = Json.obj(parsed);
              if (Json.integer(m, "id", Integer.MIN_VALUE) == wantId) found = m;
              if (m.containsKey("result") || m.containsKey("error")) last = m;
            }
          }
          break;
        }
        if (line.isEmpty()) {
          String payload = data.toString().trim();
          data.setLength(0);
          if (payload.isEmpty() || payload.equals("[DONE]")) continue;
          Object parsed = tryParse(payload);
          if (parsed instanceof List) {
            for (Object item : Json.arr(parsed)) {
              Map<String, Object> m = Json.obj(item);
              if (Json.integer(m, "id", Integer.MIN_VALUE) == wantId) found = m;
              if (m.containsKey("result") || m.containsKey("error")) last = m;
            }
          } else if (parsed instanceof Map) {
            Map<String, Object> m = Json.obj(parsed);
            if (Json.integer(m, "id", Integer.MIN_VALUE) == wantId) found = m;
            if (m.containsKey("result") || m.containsKey("error")) last = m;
          }
          continue;
        }
        if (line.startsWith("data:")) {
          if (data.length() > 0) data.append('\n');
          String d = line.substring(5);
          if (d.startsWith(" ")) d = d.substring(1);
          data.append(d);
        }
      }
    } finally {
      try { br.close(); } catch (Exception ignored) {}
    }
    return found != null ? found : last;
  }

  static Object tryParse(String text) {
    try { return Json.parse(text); } catch (Exception e) { return null; }
  }

  private static RpcResult rpcPost(
      McpServer server,
      Map<String, Object> payload,
      String sessionId,
      String protocolVersion,
      CancelToken token)
      throws ApiException {
    String url = target(server, server.url);
    HttpURLConnection conn = openConnection(server, url, postHeaders(server, sessionId, protocolVersion), "POST", HttpUtil.CONNECT_TIMEOUT_MS, 90000, token);
    try {
      byte[] bytes = Json.stringify(payload).getBytes(StandardCharsets.UTF_8);
      try {
        conn.setDoOutput(true);
        conn.setFixedLengthStreamingMode(bytes.length);
        OutputStream os = conn.getOutputStream();
        try {
          os.write(bytes);
          os.flush();
        } finally {
          os.close();
        }
      } catch (IOException e) {
        throw netError(server, url, e, token);
      }
      int code;
      try {
        code = conn.getResponseCode();
      } catch (IOException e) {
        throw netError(server, url, e, token);
      }
      String newSession = conn.getHeaderField("mcp-session-id");
      if (newSession == null || newSession.trim().isEmpty()) newSession = sessionId;
      if (code < 200 || code >= 300) {
        throw new ApiException(code, httpError(code, readErrorBody(conn)));
      }
      Object idObj = payload.get("id");
      boolean hasId = idObj instanceof Number;
      int wantId = hasId ? ((Number) idObj).intValue() : Integer.MIN_VALUE;
      if (code == 202 || code == 204 || !hasId) {
        // Notifications and accepted posts have no useful reply body.
        try {
          InputStream is = conn.getInputStream();
          if (is != null) is.close();
        } catch (Exception ignored) {}
        return new RpcResult(null, newSession);
      }
      String ct = conn.getContentType();
      ct = ct == null ? "" : ct.toLowerCase(Locale.ROOT);
      Map<String, Object> json;
      try {
        if (ct.contains("text/event-stream")) {
          json = readSseReply(conn.getInputStream(), wantId, token);
        } else {
          String raw = HttpUtil.readAll(conn.getInputStream());
          json = parsePayload(raw, wantId);
        }
      } catch (IOException e) {
        throw netError(server, url, e, token);
      }
      return new RpcResult(json, newSession);
    } finally {
      if (token != null) token.clear(conn);
      try { conn.disconnect(); } catch (Exception ignored) {}
    }
  }

  private static HttpSession initHttp(McpServer server, CancelToken token) throws ApiException {
    RpcResult init = rpcPost(server, requestMap("initialize", initParams(PROTOCOL_VERSION)), null, null, token);
    checkRpcError(init.json, "initialize");
    Map<String, Object> result = Json.obj(init.json.get("result"));
    String protocol = Json.str(result, "protocolVersion");
    if (protocol.trim().isEmpty()) protocol = PROTOCOL_VERSION;
    HttpSession session = new HttpSession();
    session.sessionId = init.sessionId;
    session.protocolVersion = protocol;
    session.serverName = Json.str(Json.obj(result.get("serverInfo")), "name");
    try {
      rpcPost(server, notificationMap("notifications/initialized", new LinkedHashMap<String, Object>()), session.sessionId, session.protocolVersion, token);
    } catch (ApiException e) {
      if (e.cancelled) throw e;
      // Some servers answer notifications with an error. Keep going: tools/list will show the real problem.
    }
    return session;
  }

  static List<ToolDef> parseTools(Map<String, Object> reply) throws ApiException {
    checkRpcError(reply, "tools/list");
    Map<String, Object> result = Json.obj(reply.get("result"));
    List<Object> rows = Json.arr(result.get("tools"));
    List<ToolDef> tools = new ArrayList<ToolDef>();
    for (Object row : rows) {
      Map<String, Object> t = Json.obj(row);
      String name = Json.str(t, "name").trim();
      if (name.isEmpty()) continue;
      String description = Json.str(t, "description");
      Map<String, Object> schema = Json.obj(t.get("inputSchema"));
      tools.add(new ToolDef(name, description, schema));
      if (tools.size() >= 64) break;
    }
    return tools;
  }

  private static ConnectResult connectHttp(McpServer server, CancelToken token) throws ApiException {
    HttpSession session = initHttp(server, token);
    RpcResult list = rpcPost(server, requestMap("tools/list", new LinkedHashMap<String, Object>()), session.sessionId, session.protocolVersion, token);
    ConnectResult out = new ConnectResult();
    out.tools = parseTools(list.json);
    out.protocolVersion = session.protocolVersion;
    out.sessionId = session.sessionId == null ? "" : session.sessionId;
    out.transport = "http";
    out.serverName = session.serverName == null ? "" : session.serverName;
    return out;
  }

  public static ConnectResult connect(McpServer raw) throws ApiException {
    return connect(raw, null);
  }

  public static ConnectResult connect(McpServer raw, CancelToken token) throws ApiException {
    McpServer server = validate(raw);
    if ("sse".equals(server.transport)) return LegacyMcp.connect(server, token);
    try {
      return connectHttp(server, token);
    } catch (ApiException e) {
      if (e.cancelled || "http".equals(server.transport)) throw e;
      if (e.status == 400 || e.status == 404 || e.status == 405 || e.status == 406) {
        try {
          return LegacyMcp.connect(server, token);
        } catch (ApiException ignored) {
          // Report the original HTTP error: it is more useful than a failed fallback.
        }
      }
      throw e;
    }
  }

  private static String callHttp(McpServer server, String toolName, Map<String, Object> args, CancelToken token) throws ApiException {
    HttpSession session = initHttp(server, token);
    Map<String, Object> params = new LinkedHashMap<String, Object>();
    params.put("name", toolName);
    params.put("arguments", args == null ? new LinkedHashMap<String, Object>() : args);
    RpcResult res = rpcPost(server, requestMap("tools/call", params), session.sessionId, session.protocolVersion, token);
    checkRpcError(res.json, "tools/call");
    return McpFormat.result(res.json.get("result"));
  }

  public static String call(McpServer raw, String toolName, Map<String, Object> args) throws ApiException {
    return call(raw, toolName, args, null);
  }

  public static String call(McpServer raw, String toolName, Map<String, Object> args, CancelToken token) throws ApiException {
    McpServer server = validate(raw);
    if (toolName == null || toolName.trim().isEmpty()) throw new ApiException(0, "The tool name is empty.");
    if ("sse".equals(server.transport)) return LegacyMcp.call(server, toolName, args, token);
    try {
      return callHttp(server, toolName, args, token);
    } catch (ApiException e) {
      if (e.cancelled || "http".equals(server.transport)) throw e;
      if (e.status == 400 || e.status == 404 || e.status == 405 || e.status == 406) {
        return LegacyMcp.call(server, toolName, args, token);
      }
      throw e;
    }
  }
}
