import com.prosedesk.app.core.*;
import com.sun.net.httpserver.*;

import java.io.*;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

/** JVM test for the shared core: JSON, chat streaming, provider fallbacks, MCP HTTP and legacy SSE. */
public class CoreTest {
  static int failures = 0;
  static int liveWarnings = 0;

  static void liveCheck(boolean ok, String name) {
    if (ok) {
      System.out.println("PASS  " + name);
    } else {
      liveWarnings++;
      System.out.println("WARN  live check failed (not fatal): " + name);
    }
  }

  static void check(boolean ok, String name) {
    System.out.println((ok ? "PASS  " : "FAIL  ") + name);
    if (!ok) failures++;
  }

  static String readBody(HttpExchange ex) throws IOException {
    ByteArrayOutputStream bos = new ByteArrayOutputStream();
    InputStream is = ex.getRequestBody();
    byte[] buf = new byte[4096];
    int n;
    while ((n = is.read(buf)) != -1) bos.write(buf, 0, n);
    return new String(bos.toByteArray(), StandardCharsets.UTF_8);
  }

  static void send(HttpExchange ex, int code, String contentType, String body) throws IOException {
    byte[] b = body.getBytes(StandardCharsets.UTF_8);
    ex.getResponseHeaders().set("Content-Type", contentType);
    ex.sendResponseHeaders(code, b.length);
    OutputStream os = ex.getResponseBody();
    os.write(b);
    os.close();
  }

  static void sendEmpty(HttpExchange ex, int code) throws IOException {
    ex.sendResponseHeaders(code, -1);
    ex.close();
  }

  public static void main(String[] args) throws Exception {
    testJson();
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.setExecutor(Executors.newCachedThreadPool());
    int port = server.getAddress().getPort();
    String base = "http://127.0.0.1:" + port;

    // --- mock OpenAI-compatible provider ---
    server.createContext("/v1/models", ex -> {
      String key = ex.getRequestHeaders().getFirst("Authorization");
      if (key == null || !key.contains("test-key")) {
        send(ex, 401, "application/json", "{\"error\":{\"message\":\"No auth credentials found\"}}");
        return;
      }
      send(ex, 200, "application/json", "{\"data\":[{\"id\":\"mock-b\"},{\"id\":\"mock-a\"},{\"id\":\"mock-c\"}]}");
    });
    server.createContext("/noauth/models", ex -> send(ex, 401, "application/json", "{\"error\":{\"message\":\"No auth credentials found\"}}"));
    server.createContext("/v1/chat/completions", ex -> {
      String raw = readBody(ex);
      Map<String, Object> body = Json.parseObject(raw);
      String model = Json.str(body, "model");
      String key = ex.getRequestHeaders().getFirst("Authorization");
      if (key == null || !key.contains("test-key")) {
        send(ex, 401, "application/json", "{\"error\":{\"message\":\"No auth credentials found\"}}");
        return;
      }
      if (model.equals("reject-temp") && body.containsKey("temperature")) {
        send(ex, 400, "application/json", "{\"error\":{\"message\":\"temperature is not supported for this model\"}}");
        return;
      }
      if (model.equals("bad-model")) {
        send(ex, 400, "application/json", "{\"error\":{\"message\":\"model not found: bad-model\"}}");
        return;
      }
      if (model.equals("fail-tools") && body.containsKey("tools")) {
        send(ex, 400, "application/json", "{\"error\":{\"message\":\"tools are not supported by this model\"}}");
        return;
      }
      if (model.equals("reject-temp")) {
        send(ex, 200, "application/json", "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"ready no-temp\"}}]}");
        return;
      }
      boolean toolsPresent = body.containsKey("tools");
      boolean stream = Json.bool(body, "stream", false);
      List<Object> msgs = Json.arr(body.get("messages"));
      Map<String, Object> lastMsg = msgs.isEmpty() ? new LinkedHashMap<>() : Json.obj(msgs.get(msgs.size() - 1));
      String lastRole = Json.str(lastMsg, "role");
      if (stream) {
        ex.getResponseHeaders().set("Content-Type", "text/event-stream");
        ex.sendResponseHeaders(200, 0);
        OutputStream os = ex.getResponseBody();
        PrintWriter pw = new PrintWriter(new OutputStreamWriter(os, StandardCharsets.UTF_8), true);
        pw.print("data: {\"choices\":[{\"delta\":{\"role\":\"assistant\"}}]}\n\n");
        pw.print("data: {\"choices\":[{\"delta\":{\"content\":\"Hello\"}}]}\n\n");
        pw.print("data: {\"choices\":[{\"delta\":{\"content\":\" world\"}}]}\n\n");
        pw.print("data: [DONE]\n\n");
        pw.flush();
        os.close();
        return;
      }
      if (toolsPresent && lastRole.equals("user")) {
        send(ex, 200, "application/json", "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"\",\"tool_calls\":[{\"id\":\"call_1\",\"type\":\"function\",\"function\":{\"name\":\"mcp_0\",\"arguments\":\"{\\\"text\\\":\\\"hi\\\"}\"}}]}}]}");
        return;
      }
      if (toolsPresent && lastRole.equals("tool")) {
        send(ex, 200, "application/json", "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"Final answer from tool result.\"}}]}");
        return;
      }
      send(ex, 200, "application/json", "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"ready\"}}]}");
    });

    // --- mock MCP Streamable HTTP server ---
    server.createContext("/mcp", ex -> {
      String raw = readBody(ex);
      Map<String, Object> msg = Json.parseObject(raw);
      String method = Json.str(msg, "method");
      String sid = ex.getRequestHeaders().getFirst("mcp-session-id");
      if (method.equals("notifications/initialized")) {
        sendEmpty(ex, 202);
        return;
      }
      if (method.equals("initialize")) {
        ex.getResponseHeaders().set("Content-Type", "text/event-stream");
        ex.getResponseHeaders().set("mcp-session-id", "sess-1");
        ex.sendResponseHeaders(200, 0);
        OutputStream os = ex.getResponseBody();
        String frame = "event: message\ndata: {\"jsonrpc\":\"2.0\",\"id\":" + Json.integer(msg, "id", 0) + ",\"result\":{\"protocolVersion\":\"2025-06-18\",\"capabilities\":{\"tools\":{}},\"serverInfo\":{\"name\":\"MockMCP\",\"version\":\"1.0\"}}}\n\n";
        os.write(frame.getBytes(StandardCharsets.UTF_8));
        os.close();
        return;
      }
      if (!"sess-1".equals(sid)) {
        send(ex, 400, "application/json", "{\"error\":{\"message\":\"missing session\"}}");
        return;
      }
      if (method.equals("tools/list")) {
        send(ex, 200, "application/json", "{\"jsonrpc\":\"2.0\",\"id\":" + Json.integer(msg, "id", 0) + ",\"result\":{\"tools\":[{\"name\":\"echo\",\"description\":\"Echo text\",\"inputSchema\":{\"type\":\"object\",\"properties\":{\"text\":{\"type\":\"string\"}},\"required\":[\"text\"]}}]}}");
        return;
      }
      if (method.equals("tools/call")) {
        Map<String, Object> params = Json.obj(msg.get("params"));
        Map<String, Object> a = Json.obj(params.get("arguments"));
        String text = Json.str(a, "text");
        ex.getResponseHeaders().set("Content-Type", "text/event-stream");
        ex.sendResponseHeaders(200, 0);
        OutputStream os = ex.getResponseBody();
        String frame = "event: message\ndata: {\"jsonrpc\":\"2.0\",\"id\":" + Json.integer(msg, "id", 0) + ",\"result\":{\"content\":[{\"type\":\"text\",\"text\":\"echo: " + text + "\"}]}}\n\n";
        os.write(frame.getBytes(StandardCharsets.UTF_8));
        os.close();
        return;
      }
      send(ex, 404, "application/json", "{\"error\":{\"message\":\"unknown method\"}}");
    });

    // --- mock legacy HTTP+SSE MCP server ---
    final Object legacyLock = new Object();
    final OutputStream[] legacyStream = new OutputStream[1];
    server.createContext("/legacy", ex -> {
      String path = ex.getRequestURI().getPath();
      if (ex.getRequestMethod().equals("GET") && path.equals("/legacy")) {
        ex.getResponseHeaders().set("Content-Type", "text/event-stream");
        ex.sendResponseHeaders(200, 0);
        OutputStream os = ex.getResponseBody();
        synchronized (legacyLock) {
          legacyStream[0] = os;
          os.write("event: endpoint\ndata: /legacy/messages?session=abc\n\n".getBytes(StandardCharsets.UTF_8));
          os.flush();
        }
        try { Thread.sleep(8000); } catch (InterruptedException ignored) {}
        try { os.close(); } catch (IOException ignored) {}
        return;
      }
      if (ex.getRequestMethod().equals("POST") && path.equals("/legacy/messages")) {
        String raw = readBody(ex);
        Map<String, Object> msg = Json.parseObject(raw);
        String method = Json.str(msg, "method");
        if (method.equals("notifications/initialized")) {
          sendEmpty(ex, 202);
          return;
        }
        String reply;
        if (method.equals("initialize")) {
          reply = "{\"jsonrpc\":\"2.0\",\"id\":" + Json.integer(msg, "id", 0) + ",\"result\":{\"protocolVersion\":\"2024-11-05\",\"capabilities\":{\"tools\":{}},\"serverInfo\":{\"name\":\"LegacyMCP\"}}}";
        } else if (method.equals("tools/list")) {
          reply = "{\"jsonrpc\":\"2.0\",\"id\":" + Json.integer(msg, "id", 0) + ",\"result\":{\"tools\":[{\"name\":\"ping\",\"description\":\"Ping\",\"inputSchema\":{\"type\":\"object\",\"properties\":{}}}]}}";
        } else if (method.equals("tools/call")) {
          reply = "{\"jsonrpc\":\"2.0\",\"id\":" + Json.integer(msg, "id", 0) + ",\"result\":{\"content\":[{\"type\":\"text\",\"text\":\"pong\"}]}}";
        } else {
          reply = "{\"jsonrpc\":\"2.0\",\"id\":" + Json.integer(msg, "id", 0) + ",\"error\":{\"message\":\"unknown method\"}}";
        }
        sendEmpty(ex, 202);
        synchronized (legacyLock) {
          OutputStream os = legacyStream[0];
          if (os != null) {
            os.write(("event: message\ndata: " + reply + "\n\n").getBytes(StandardCharsets.UTF_8));
            os.flush();
          }
        }
        return;
      }
      send(ex, 404, "text/plain", "not found");
    });
    server.start();
    try {
      Provider provider = new Provider("p1", "Mock", base + "/v1", "test-key", Arrays.asList("mock-a"));
      List<String> models = ChatClient.listModels(provider);
      check(models.equals(Arrays.asList("mock-a", "mock-b", "mock-c")), "listModels parses and sorts: " + models);

      try {
        ChatClient.listModels(new Provider("p2", "Bad", base + "/noauth", "x", null));
        check(false, "401 should throw");
      } catch (ApiException e) {
        check(e.status == 401 && e.getMessage().contains("Check the API key") && e.getMessage().contains("No auth credentials found"), "401 error is clear: " + e.getMessage());
      }

      String testReply = ChatClient.testProvider(provider, "mock-a");
      check(testReply.equals("ready"), "testProvider returns reply: " + testReply);

      List<String> deltas = new ArrayList<>();
      List<ChatMsg> msgs = new ArrayList<>();
      msgs.add(new ChatMsg("user", "hi"));
      ChatClient.ChatResult streamed = ChatClient.chat(provider, "mock-a", msgs, null, 0.2, true, null, deltas::add);
      check(streamed.content.equals("Hello world") && deltas.equals(Arrays.asList("Hello", " world")), "streaming returns full text and deltas: " + streamed.content + " " + deltas);

      ChatClient.ChatResult noTemp = ChatClient.chat(provider, "reject-temp", msgs, null, 0.2, true, null, null);
      check(noTemp.content.equals("ready no-temp"), "temperature fallback works: " + noTemp.content);

      try {
        ChatClient.chat(provider, "bad-model", msgs, null, 0.2, true, null, null);
        check(false, "bad model should throw");
      } catch (ApiException e) {
        check(e.getMessage().contains("model not found") && !e.getMessage().contains("temperature"), "model error passes through: " + e.getMessage());
      }

      List<ToolDef> fakeTools = new ArrayList<>();
      fakeTools.add(new ToolDef("mcp_0", "Echo", Json.map("type", "object", "properties", Json.map())));
      ChatClient.ChatResult plain = ChatClient.chat(provider, "fail-tools", msgs, fakeTools, 0.2, true, null, null);
      check(plain.content.equals("ready") && plain.toolCalls.isEmpty(), "tool rejection falls back to plain chat: " + plain.content);

      McpServer mcp = new McpServer();
      mcp.id = "s1"; mcp.name = "MockMCP"; mcp.url = base + "/mcp"; mcp.transport = "auto";
      McpClient.ConnectResult conn = McpClient.connect(mcp);
      check(conn.transport.equals("http") && conn.protocolVersion.equals("2025-06-18") && conn.tools.size() == 1 && conn.tools.get(0).name.equals("echo") && conn.serverName.equals("MockMCP"), "MCP Streamable HTTP connect works: tools=" + conn.tools.size() + " protocol=" + conn.protocolVersion);
      String toolResult = McpClient.call(mcp, "echo", Json.map("text", "hello"));
      check(toolResult.equals("echo: hello"), "MCP HTTP tool call works: " + toolResult);

      Provider toolProvider = new Provider("p1", "Mock", base + "/v1", "test-key", Arrays.asList("mock-a"));
      ChatMsg user = new ChatMsg("user", "use the tool");
      ChatClient.ChatResult first = ChatClient.chat(toolProvider, "mock-a", Collections.singletonList(user), fakeTools, 0.2, false, null, null);
      check(first.toolCalls.size() == 1 && first.toolCalls.get(0).name.equals("mcp_0") && first.toolCalls.get(0).arguments.contains("hi"), "model tool_calls parsed: " + first.toolCalls.size());
      if (!first.toolCalls.isEmpty()) {
        List<ChatMsg> convo = new ArrayList<>();
        convo.add(user);
        ChatMsg assistant = new ChatMsg("assistant", first.content);
        assistant.toolCalls = first.toolCalls;
        convo.add(assistant);
        convo.add(ChatMsg.toolResult(first.toolCalls.get(0).id, first.toolCalls.get(0).name, toolResult));
        ChatClient.ChatResult second = ChatClient.chat(toolProvider, "mock-a", convo, fakeTools, 0.2, false, null, null);
        check(second.content.equals("Final answer from tool result."), "final answer after tool result: " + second.content);
      }

      McpServer legacy = new McpServer();
      legacy.id = "s2"; legacy.name = "LegacyMCP"; legacy.url = base + "/legacy"; legacy.transport = "auto";
      McpClient.ConnectResult lconn = McpClient.connect(legacy);
      check(lconn.transport.equals("sse") && lconn.tools.size() == 1 && lconn.tools.get(0).name.equals("ping") && lconn.protocolVersion.equals("2024-11-05"), "MCP legacy SSE fallback connect works: tools=" + lconn.tools.size() + " transport=" + lconn.transport);
      String pong = McpClient.call(legacy, "ping", Json.map());
      check(pong.equals("pong"), "MCP legacy SSE tool call works: " + pong);

      CancelToken token = new CancelToken();
      token.cancel();
      try {
        ChatClient.chat(provider, "mock-a", msgs, null, 0.2, true, token, null);
        check(false, "cancelled token should throw");
      } catch (ApiException e) {
        check(e.cancelled, "cancel token stops a request: " + e.getMessage());
      }

      System.out.println("-- live checks --");
      try {
        Provider live = new Provider("live", "OpenRouter", "https://openrouter.ai/api/v1", "", null);
        List<String> liveModels = ChatClient.listModels(live);
        liveCheck(liveModels.size() > 20, "live OpenRouter model list: " + liveModels.size() + " models");
      } catch (Exception e) {
        System.out.println("INFO  live OpenRouter model list skipped: " + e.getMessage());
      }
      try {
        Provider live = new Provider("live", "OpenRouter", "https://openrouter.ai/api/v1", "not-a-real-key", null);
        ChatClient.chat(live, "openai/gpt-4o-mini", msgs, null, 0.2, false, null, null);
        System.out.println("INFO  live OpenRouter accepted a fake key (unexpected)");
      } catch (ApiException e) {
        liveCheck(e.status == 401 || e.status == 402 || e.status == 403, "live provider gives a clear auth error: " + e.getMessage());
      }
      try {
        McpServer deep = new McpServer();
        deep.id = "live"; deep.name = "DeepWiki"; deep.url = "https://mcp.deepwiki.com/mcp"; deep.transport = "auto";
        McpClient.ConnectResult c = McpClient.connect(deep);
        liveCheck(c.tools.size() >= 2, "live DeepWiki MCP: " + c.tools.size() + " tools, protocol " + c.protocolVersion + " (" + c.transport + ")");
        String out = McpClient.call(deep, "read_wiki_structure", Json.map("repoName", "justfukkinoff-oss/pro-se-desk"));
        liveCheck(out.length() > 0, "live DeepWiki tool call returned " + out.length() + " chars");
      } catch (Exception e) {
        System.out.println("INFO  live DeepWiki test skipped: " + e.getMessage());
      }
    } finally {
      server.stop(0);
    }
    System.out.println(failures == 0
        ? "ALL CORE TESTS PASSED" + (liveWarnings == 0 ? "" : " (" + liveWarnings + " live warning(s), network only)")
        : failures + " TEST(S) FAILED");
    System.exit(failures == 0 ? 0 : 1);
  }

  static void testJson() {
    Map<String, Object> m = Json.map("a", "x\"y\n", "b", Json.list(1L, true, null, Json.map("k", 2.5)));
    String s = Json.stringify(m);
    Map<String, Object> back = Json.parseObject(s);
    check(Json.str(back, "a").equals("x\"y\n") && Json.arr(back.get("b")).size() == 4 && Json.dbl(Json.obj(Json.arr(back.get("b")).get(3)), "k", 0) == 2.5, "JSON round trip works");
    check(Json.str(Json.obj(Json.parseObject("{\"x\":{\"message\":\"bad\"}}").get("x")), "message").equals("bad"), "JSON nested objects work");
  }
}
