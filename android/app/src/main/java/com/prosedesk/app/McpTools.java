package com.prosedesk.app;

import com.prosedesk.app.core.ApiException;
import com.prosedesk.app.core.Json;
import com.prosedesk.app.core.McpClient;
import com.prosedesk.app.core.McpServer;
import com.prosedesk.app.core.ToolDef;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Connects enabled MCP servers and maps their tools to safe alias names for the model. */
public final class McpTools {
  private McpTools() {}

  public static final int MAX_TOOLS = 24;
  private static final long CACHE_MS = 10 * 60 * 1000L;

  private static final class CacheEntry {
    McpClient.ConnectResult result;
    long at;
  }

  private static final Map<String, CacheEntry> CACHE = new HashMap<String, CacheEntry>();

  public static class ToolRef {
    public McpServer server;
    public String toolName;
  }

  public static class Loaded {
    public List<ToolDef> defs = new ArrayList<ToolDef>();
    public Map<String, ToolRef> byAlias = new LinkedHashMap<String, ToolRef>();
    public List<String> errors = new ArrayList<String>();
  }

  private static String cacheKey(McpServer s) {
    return s.id + "|" + s.url + "|" + s.transport + "|" + s.proxyUrl + "|" + Json.stringify(s.headers);
  }

  public static synchronized void clearCache() {
    CACHE.clear();
  }

  public static McpClient.ConnectResult connectCached(McpServer server) throws ApiException {
    String key = cacheKey(server);
    CacheEntry entry;
    synchronized (McpTools.class) {
      entry = CACHE.get(key);
      if (entry != null && System.currentTimeMillis() - entry.at < CACHE_MS) return entry.result;
    }
    McpClient.ConnectResult fresh = McpClient.connect(server);
    CacheEntry freshEntry = new CacheEntry();
    freshEntry.result = fresh;
    freshEntry.at = System.currentTimeMillis();
    synchronized (McpTools.class) {
      CACHE.put(key, freshEntry);
    }
    return fresh;
  }

  public static Loaded load(List<McpServer> servers) {
    Loaded out = new Loaded();
    if (servers == null) return out;
    int count = 0;
    outer:
    for (McpServer server : servers) {
      if (server == null || !server.enabled || server.url.trim().isEmpty()) continue;
      try {
        McpClient.ConnectResult conn = connectCached(server);
        for (ToolDef tool : conn.tools) {
          if (count >= MAX_TOOLS) break outer;
          String alias = "mcp_" + count;
          String description = tool.description == null || tool.description.trim().isEmpty() ? tool.name : tool.description;
          description = description + " (MCP server: " + server.name + ")";
          if (description.length() > 900) description = description.substring(0, 900);
          ToolDef def = new ToolDef(alias, description, tool.parameters);
          out.defs.add(def);
          ToolRef ref = new ToolRef();
          ref.server = server;
          ref.toolName = tool.name;
          out.byAlias.put(alias, ref);
          count++;
        }
      } catch (ApiException e) {
        out.errors.add((server.name == null || server.name.trim().isEmpty() ? server.url : server.name) + ": " + e.getMessage());
      } catch (RuntimeException e) {
        out.errors.add((server.name == null || server.name.trim().isEmpty() ? server.url : server.name) + ": " + e.getMessage());
      }
    }
    return out;
  }
}
