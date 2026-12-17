package com.prosedesk.app.core;

import java.util.LinkedHashMap;
import java.util.Map;

/** One function call that the model asked for. */
public class ToolCall {
  public String id = "";
  public String name = "";
  public String arguments = "{}";

  public ToolCall() {}

  public ToolCall(String id, String name, String arguments) {
    this.id = id;
    this.name = name;
    this.arguments = arguments == null ? "{}" : arguments;
  }

  public Map<String, Object> toApiMap() {
    Map<String, Object> fn = new LinkedHashMap<String, Object>();
    fn.put("name", name);
    fn.put("arguments", arguments == null || arguments.trim().isEmpty() ? "{}" : arguments);
    Map<String, Object> out = new LinkedHashMap<String, Object>();
    out.put("id", id);
    out.put("type", "function");
    out.put("function", fn);
    return out;
  }
}
