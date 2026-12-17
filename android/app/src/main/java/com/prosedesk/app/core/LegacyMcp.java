package com.prosedesk.app.core;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/** Legacy MCP HTTP+SSE transport: one long GET event stream plus POST requests to its endpoint. */
final class LegacyMcp {
  private LegacyMcp() {}

  private static final class Pending {
    Map<String, Object> msg;
    boolean done;
  }

  private static final class LegacySession {
    McpServer server;
    HttpURLConnection conn;
    BufferedReader reader;
    volatile boolean closed;
    final Object lock = new Object();
    String endpoint;
    boolean endpointDone;
    String endpointError;
    final Map<Integer, Pending> pending = new HashMap<Integer, Pending>();

    void start() throws ApiException {
      String url = McpClient.target(server, server.url);
      Map<String, String> headers = new LinkedHashMap<String, String>();
      headers.put("Accept", "text/event-stream");
      headers.put("Cache-Control", "no-cache");
      headers.put("User-Agent", ChatClient.USER_AGENT);
      headers.put("Accept-Encoding", "identity");
      headers.putAll(McpClient.baseHeaders(server));
      conn = McpClient.openConnection(server, url, headers, "GET", HttpUtil.CONNECT_TIMEOUT_MS, 0, null);
      try {
        int code = conn.getResponseCode();
        if (code < 200 || code >= 300) {
          throw new ApiException(code, "MCP HTTP " + code + ": the server did not open an event stream at this URL.");
        }
        InputStream is = conn.getInputStream();
        if (is == null) throw new ApiException(0, "The MCP server opened no event stream at this URL.");
        reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
      } catch (IOException e) {
        throw McpClient.netError(server, url, e, null);
      }
      Thread t = new Thread(new Runnable() {
        @Override public void run() {
          readLoop();
        }
      }, "mcp-sse-reader");
      t.setDaemon(true);
      t.start();
    }

    private void readLoop() {
      try {
        String event = "message";
        StringBuilder data = new StringBuilder();
        String line;
        while (!closed) {
          line = reader.readLine();
          if (line == null) break;
          if (line.isEmpty()) {
            dispatch(event, data.toString());
            event = "message";
            data.setLength(0);
            continue;
          }
          if (line.startsWith("event:")) {
            event = line.substring(6).trim();
          } else if (line.startsWith("data:")) {
            String d = line.substring(5);
            if (d.startsWith(" ")) d = d.substring(1);
            if (data.length() > 0) data.append('\n');
            data.append(d);
          }
        }
        if (data.length() > 0) dispatch(event, data.toString());
        synchronized (lock) {
          if (!endpointDone) {
            endpointDone = true;
            endpointError = "The MCP server closed the event stream before sending a POST endpoint.";
          }
          for (Pending p : pending.values()) {
            if (!p.done) {
              p.done = true;
              p.msg = null;
            }
          }
          lock.notifyAll();
        }
      } catch (Exception e) {
        String message = e.getMessage() == null ? "connection closed" : e.getMessage();
        synchronized (lock) {
          if (!endpointDone) {
            endpointDone = true;
            endpointError = "The event stream failed before the server sent a POST endpoint: " + message;
          }
          for (Pending p : pending.values()) {
            if (!p.done) {
              p.done = true;
              p.msg = null;
            }
          }
          lock.notifyAll();
        }
      }
    }

    private void dispatch(String event, String payload) {
      String text = payload == null ? "" : payload.trim();
      if (text.isEmpty()) return;
      if (event.equals("endpoint")) {
        try {
          URL base = new URL(server.url);
          String resolved = new URL(base, text).toString();
          synchronized (lock) {
            endpoint = resolved;
            endpointDone = true;
            lock.notifyAll();
          }
        } catch (Exception e) {
          synchronized (lock) {
            endpointDone = true;
            endpointError = "The MCP server sent a bad POST endpoint: " + text;
            lock.notifyAll();
          }
        }
        return;
      }
      Object parsed = McpClient.tryParse(text);
      if (!(parsed instanceof Map)) return;
      Map<String, Object> msg = Json.obj(parsed);
      Object idObj = msg.get("id");
      if (!(idObj instanceof Number)) return;
      int id = ((Number) idObj).intValue();
      synchronized (lock) {
        Pending p = pending.get(Integer.valueOf(id));
        if (p != null && !p.done) {
          p.msg = msg;
          p.done = true;
          lock.notifyAll();
        }
      }
    }

    void awaitEndpoint() throws ApiException {
      synchronized (lock) {
        long deadline = System.currentTimeMillis() + 20000L;
        long now = System.currentTimeMillis();
        while (!endpointDone && now < deadline) {
          try {
            lock.wait(deadline - now);
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            break;
          }
          now = System.currentTimeMillis();
        }
        if (endpoint == null || endpoint.isEmpty()) {
          throw new ApiException(0, endpointError != null && !endpointError.isEmpty()
              ? endpointError
              : "The MCP server did not send a POST endpoint within 20 seconds.");
        }
      }
    }

    private Map<String, String> legacyPostHeaders() {
      Map<String, String> h = new LinkedHashMap<String, String>();
      h.put("Content-Type", "application/json");
      h.put("Accept", "application/json, text/event-stream");
      h.put("User-Agent", ChatClient.USER_AGENT);
      h.put("Accept-Encoding", "identity");
      h.putAll(McpClient.baseHeaders(server));
      return h;
    }

    private void post(Map<String, Object> payload) throws ApiException {
      HttpUtil.Resp r = HttpUtil.request("POST", endpoint, legacyPostHeaders(), Json.stringify(payload), HttpUtil.CONNECT_TIMEOUT_MS, 30000, null);
      if (r.code < 200 || r.code >= 300) throw new ApiException(r.code, McpClient.httpError(r.code, r.body));
    }

    Map<String, Object> request(String method, Map<String, Object> params) throws ApiException {
      Map<String, Object> msg = McpClient.requestMap(method, params);
      int id = ((Number) msg.get("id")).intValue();
      Pending p = new Pending();
      synchronized (lock) {
        pending.put(Integer.valueOf(id), p);
      }
      try {
        post(msg);
        synchronized (lock) {
          long deadline = System.currentTimeMillis() + 60000L;
          long now = System.currentTimeMillis();
          while (!p.done && now < deadline) {
            try {
              lock.wait(deadline - now);
            } catch (InterruptedException e) {
              Thread.currentThread().interrupt();
              break;
            }
            now = System.currentTimeMillis();
          }
          if (!p.done) {
            pending.remove(Integer.valueOf(id));
            throw new ApiException(0, "MCP request timed out: " + method);
          }
        }
      } finally {
        synchronized (lock) {
          pending.remove(Integer.valueOf(id));
        }
      }
      if (p.msg == null) throw new ApiException(0, "The MCP server closed the event stream before it answered " + method + ".");
      McpClient.checkRpcError(p.msg, method);
      return Json.obj(p.msg.get("result"));
    }

    void notifyServer(String method, Map<String, Object> params) {
      try {
        post(McpClient.notificationMap(method, params));
      } catch (Exception ignored) {
        // A notification error is not fatal. The next request will show the real error.
      }
    }

    void close() {
      closed = true;
      synchronized (lock) {
        for (Pending p : pending.values()) {
          if (!p.done) {
            p.done = true;
            p.msg = null;
          }
        }
        lock.notifyAll();
      }
      if (reader != null) {
        try { reader.close(); } catch (Exception ignored) {}
      }
      if (conn != null) {
        try { conn.disconnect(); } catch (Exception ignored) {}
      }
    }
  }

  static McpClient.ConnectResult connect(McpServer server, CancelToken token) throws ApiException {
    LegacySession session = new LegacySession();
    session.server = server;
    try {
      session.start();
      session.awaitEndpoint();
      Map<String, Object> init = session.request("initialize", McpClient.initParams(McpClient.LEGACY_PROTOCOL_VERSION));
      String protocol = Json.str(init, "protocolVersion");
      if (protocol.trim().isEmpty()) protocol = McpClient.LEGACY_PROTOCOL_VERSION;
      session.notifyServer("notifications/initialized", new LinkedHashMap<String, Object>());
      Map<String, Object> list = session.request("tools/list", new LinkedHashMap<String, Object>());
      Map<String, Object> wrapped = new LinkedHashMap<String, Object>();
      wrapped.put("result", list);
      McpClient.ConnectResult out = new McpClient.ConnectResult();
      out.tools = McpClient.parseTools(wrapped);
      out.protocolVersion = protocol;
      out.transport = "sse";
      out.serverName = Json.str(Json.obj(init.get("serverInfo")), "name");
      return out;
    } finally {
      session.close();
    }
  }

  static String call(McpServer server, String toolName, Map<String, Object> args, CancelToken token) throws ApiException {
    LegacySession session = new LegacySession();
    session.server = server;
    try {
      session.start();
      session.awaitEndpoint();
      session.request("initialize", McpClient.initParams(McpClient.LEGACY_PROTOCOL_VERSION));
      session.notifyServer("notifications/initialized", new LinkedHashMap<String, Object>());
      Map<String, Object> params = new LinkedHashMap<String, Object>();
      params.put("name", toolName);
      params.put("arguments", args == null ? new LinkedHashMap<String, Object>() : args);
      Map<String, Object> result = session.request("tools/call", params);
      return McpFormat.result(result);
    } finally {
      session.close();
    }
  }
}
