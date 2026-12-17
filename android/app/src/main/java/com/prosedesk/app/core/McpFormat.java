package com.prosedesk.app.core;

import java.util.List;
import java.util.Map;

/** Turns an MCP tools/call result into plain text for the model. */
final class McpFormat {
  private McpFormat() {}

  private static final int MAX_TOOL_RESULT = 12000;

  static String result(Object resultRaw) {
    Map<String, Object> result = Json.obj(resultRaw);
    boolean isError = Json.bool(result, "isError", false);
    StringBuilder sb = new StringBuilder();
    List<Object> content = Json.arr(result.get("content"));
    for (Object item : content) {
      Map<String, Object> c = Json.obj(item);
      String type = Json.str(c, "type");
      if (type.equals("text")) {
        sb.append(Json.str(c, "text")).append('\n');
      } else if (type.equals("resource")) {
        Map<String, Object> res = Json.obj(c.get("resource"));
        String text = Json.str(res, "text");
        if (!text.isEmpty()) sb.append(text).append('\n');
        else sb.append("[resource] ").append(Json.str(res, "uri")).append('\n');
      } else if (type.equals("resource_link")) {
        sb.append("[resource] ")
            .append(Json.str(c, "title").isEmpty() ? Json.str(c, "name") : Json.str(c, "title"))
            .append(' ')
            .append(Json.str(c, "uri"))
            .append('\n');
      } else if (type.equals("image")) {
        sb.append("[image content]\n");
      } else if (type.equals("audio")) {
        sb.append("[audio content]\n");
      } else if (!c.isEmpty()) {
        sb.append(Json.stringify(c)).append('\n');
      }
    }
    if (sb.toString().trim().isEmpty() && result.get("structuredContent") != null) {
      sb.append(Json.stringify(result.get("structuredContent")));
    }
    if (sb.toString().trim().isEmpty() && resultRaw != null) sb.append(Json.stringify(resultRaw));
    String text = sb.toString().trim();
    if (isError) text = "Tool reported an error:\n" + text;
    if (text.length() > MAX_TOOL_RESULT) text = text.substring(0, MAX_TOOL_RESULT) + "\n…[truncated]";
    return text;
  }
}
