package com.prosedesk.app.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** An MCP server entry saved by the user. */
public class McpServer {
  public String id = "";
  public String name = "";
  public String url = "";
  public Map<String, String> headers = new LinkedHashMap<String, String>();
  public boolean enabled = true;
  /** auto, http, or sse. */
  public String transport = "auto";
  public String proxyUrl = "";
  public List<String> lastTools = new ArrayList<String>();
  public String lastError = "";
  public String lastProtocol = "";

  public McpServer copy() {
    McpServer s = new McpServer();
    s.id = id;
    s.name = name;
    s.url = url;
    s.headers = new LinkedHashMap<String, String>(headers);
    s.enabled = enabled;
    s.transport = transport;
    s.proxyUrl = proxyUrl;
    s.lastTools = new ArrayList<String>(lastTools);
    s.lastError = lastError;
    s.lastProtocol = lastProtocol;
    return s;
  }

  public Map<String, Object> toMap() {
    Map<String, Object> m = new LinkedHashMap<String, Object>();
    m.put("id", id);
    m.put("name", name);
    m.put("url", url);
    Map<String, Object> hs = new LinkedHashMap<String, Object>();
    for (Map.Entry<String, String> e : headers.entrySet()) hs.put(e.getKey(), e.getValue());
    m.put("headers", hs);
    m.put("enabled", enabled);
    m.put("transport", transport);
    m.put("proxyUrl", proxyUrl);
    List<Object> tools = new ArrayList<Object>();
    for (String tool : lastTools) tools.add(tool);
    m.put("lastTools", tools);
    m.put("lastError", lastError);
    m.put("lastProtocol", lastProtocol);
    return m;
  }

  public static McpServer fromMap(Map<String, Object> m) {
    McpServer s = new McpServer();
    if (m == null) return s;
    s.id = Json.str(m, "id");
    s.name = Json.str(m, "name");
    s.url = Json.str(m, "url");
    Map<String, Object> hs = Json.obj(m.get("headers"));
    for (Map.Entry<String, Object> e : hs.entrySet()) {
      if (e.getValue() != null) s.headers.put(e.getKey(), String.valueOf(e.getValue()));
    }
    s.enabled = Json.bool(m, "enabled", true);
    s.transport = Json.str(m, "transport", "auto");
    if (s.transport.isEmpty()) s.transport = "auto";
    s.proxyUrl = Json.str(m, "proxyUrl");
    for (Object t : Json.arr(m.get("lastTools"))) {
      if (t instanceof String) s.lastTools.add((String) t);
    }
    s.lastError = Json.str(m, "lastError");
    s.lastProtocol = Json.str(m, "lastProtocol");
    return s;
  }
}
