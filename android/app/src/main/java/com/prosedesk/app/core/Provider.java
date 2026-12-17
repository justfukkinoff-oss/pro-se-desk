package com.prosedesk.app.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** An OpenAI-compatible model provider. */
public class Provider {
  public String id = "";
  public String name = "";
  public String baseUrl = "";
  public String apiKey = "";
  public List<String> chatModels = new ArrayList<String>();

  public Provider() {}

  public Provider(String id, String name, String baseUrl, String apiKey, List<String> chatModels) {
    this.id = id;
    this.name = name;
    this.baseUrl = baseUrl;
    this.apiKey = apiKey;
    if (chatModels != null) this.chatModels = new ArrayList<String>(chatModels);
  }

  public Provider copy() {
    return new Provider(id, name, baseUrl, apiKey, chatModels);
  }

  public Map<String, Object> toMap() {
    Map<String, Object> m = new LinkedHashMap<String, Object>();
    m.put("id", id);
    m.put("name", name);
    m.put("baseUrl", baseUrl);
    m.put("apiKey", apiKey);
    List<Object> models = new ArrayList<Object>();
    for (String model : chatModels) models.add(model);
    m.put("chatModels", models);
    return m;
  }

  public static Provider fromMap(Map<String, Object> m) {
    Provider p = new Provider();
    if (m == null) return p;
    p.id = Json.str(m, "id");
    p.name = Json.str(m, "name");
    p.baseUrl = Json.str(m, "baseUrl");
    p.apiKey = Json.str(m, "apiKey");
    for (Object item : Json.arr(m.get("chatModels"))) {
      if (item instanceof String && !((String) item).trim().isEmpty()) p.chatModels.add((String) item);
    }
    return p;
  }
}
