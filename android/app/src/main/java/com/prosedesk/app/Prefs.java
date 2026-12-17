package com.prosedesk.app;

import android.content.Context;
import android.content.SharedPreferences;

import com.prosedesk.app.core.Json;
import com.prosedesk.app.core.Skills;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Small settings store backed by SharedPreferences. API keys live in provider records in SQLite. */
public final class Prefs {
  private final SharedPreferences sp;

  public Prefs(Context context) {
    sp = context.getApplicationContext().getSharedPreferences("prosedesk_settings", Context.MODE_PRIVATE);
  }

  public String providerId() { return sp.getString("providerId", ""); }
  public void setProviderId(String value) { sp.edit().putString("providerId", value == null ? "" : value).apply(); }

  public String model() { return sp.getString("model", ""); }
  public void setModel(String value) { sp.edit().putString("model", value == null ? "" : value).apply(); }

  public float temperature() { return sp.getFloat("temperature", 0.2f); }
  public void setTemperature(float value) { sp.edit().putFloat("temperature", value).apply(); }

  public boolean useMcp() { return sp.getBoolean("useMcp", true); }
  public void setUseMcp(boolean value) { sp.edit().putBoolean("useMcp", value).apply(); }

  public boolean includeMemories() { return sp.getBoolean("includeMemories", true); }
  public void setIncludeMemories(boolean value) { sp.edit().putBoolean("includeMemories", value).apply(); }

  public Set<String> enabledSkills() {
    Set<String> out = new LinkedHashSet<String>();
    if (!sp.contains("skills")) {
      for (String id : Skills.DEFAULT_ENABLED) out.add(id);
      return out;
    }
    String raw = sp.getString("skills", "[]");
    try {
      for (Object item : Json.arr(Json.parse(raw))) {
        if (item instanceof String && Skills.find((String) item) != null) out.add((String) item);
      }
    } catch (Exception ignored) {
      // Treat bad JSON as no skills.
    }
    return out;
  }

  public List<String> enabledSkillList() {
    return new ArrayList<String>(enabledSkills());
  }

  public void setEnabledSkills(Collection<String> ids) {
    List<Object> list = new ArrayList<Object>();
    for (String id : ids) if (Skills.find(id) != null) list.add(id);
    sp.edit().putString("skills", Json.stringify(list)).apply();
  }

  public void clear() {
    sp.edit().clear().apply();
  }
}
