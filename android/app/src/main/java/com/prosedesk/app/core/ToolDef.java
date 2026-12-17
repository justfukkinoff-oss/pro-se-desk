package com.prosedesk.app.core;

import java.util.LinkedHashMap;
import java.util.Map;

/** A function tool that the model can call. */
public class ToolDef {
  public String name = "";
  public String description = "";
  public Map<String, Object> parameters = new LinkedHashMap<String, Object>();

  public ToolDef() {}

  public ToolDef(String name, String description, Map<String, Object> parameters) {
    this.name = name;
    this.description = description == null ? "" : description;
    if (parameters != null) this.parameters = parameters;
  }

  public Map<String, Object> toApiMap() {
    Map<String, Object> fn = new LinkedHashMap<String, Object>();
    fn.put("name", name);
    fn.put("description", description);
    Map<String, Object> schema = parameters;
    if (!"object".equals(Json.str(schema, "type", "object"))) schema.put("type", "object");
    if (!schema.containsKey("properties")) schema.put("properties", new LinkedHashMap<String, Object>());
    fn.put("parameters", schema);
    Map<String, Object> out = new LinkedHashMap<String, Object>();
    out.put("type", "function");
    out.put("function", fn);
    return out;
  }
}
