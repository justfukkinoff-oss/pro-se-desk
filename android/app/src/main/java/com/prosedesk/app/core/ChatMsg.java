package com.prosedesk.app.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** One message in the OpenAI chat format. */
public class ChatMsg {
  public String role = "user";
  public String content = "";
  public String toolCallId = "";
  public String name = "";
  public List<ToolCall> toolCalls = new ArrayList<ToolCall>();

  public ChatMsg() {}

  public ChatMsg(String role, String content) {
    this.role = role;
    this.content = content == null ? "" : content;
  }

  public static ChatMsg toolResult(String callId, String toolName, String content) {
    ChatMsg m = new ChatMsg("tool", content == null ? "" : content);
    m.toolCallId = callId == null ? "" : callId;
    m.name = toolName == null ? "" : toolName;
    return m;
  }

  public Map<String, Object> toApiMap() {
    Map<String, Object> out = new LinkedHashMap<String, Object>();
    out.put("role", role);
    out.put("content", content == null ? "" : content);
    if ("tool".equals(role)) {
      out.put("tool_call_id", toolCallId);
      if (name != null && !name.isEmpty()) out.put("name", name);
    }
    if (toolCalls != null && !toolCalls.isEmpty()) {
      List<Object> calls = new ArrayList<Object>();
      for (ToolCall call : toolCalls) calls.add(call.toApiMap());
      out.put("tool_calls", calls);
    }
    return out;
  }
}
