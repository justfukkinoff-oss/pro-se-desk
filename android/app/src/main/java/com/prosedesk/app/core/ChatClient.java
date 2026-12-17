package com.prosedesk.app.core;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

/**
 * Talks to any OpenAI-compatible chat endpoint. Native code has no browser CORS limits.
 * It streams replies when no tools are used, and falls back cleanly for strict providers.
 */
public final class ChatClient {
  private ChatClient() {}

  public static final String USER_AGENT = "ProSeDesk/1.0 (Android)";

  public static final class Preset {
    public final String name;
    public final String baseUrl;
    public final String[] models;
    public final String note;

    Preset(String name, String baseUrl, String[] models, String note) {
      this.name = name;
      this.baseUrl = baseUrl;
      this.models = models;
      this.note = note;
    }
  }

  public static final Preset[] PROVIDER_PRESETS = new Preset[] {
    new Preset(
        "OpenRouter",
        "https://openrouter.ai/api/v1",
        new String[] {
          "openai/gpt-4o-mini",
          "anthropic/claude-sonnet-4",
          "google/gemini-2.0-flash-001",
          "meta-llama/llama-3.3-70b-instruct"
        },
        "Many models behind one key. Good default."),
    new Preset(
        "NVIDIA NIM",
        "https://integrate.api.nvidia.com/v1",
        new String[] {"meta/llama-3.3-70b-instruct", "nvidia/llama-3.1-nemotron-70b-instruct"},
        ""),
    new Preset(
        "Groq",
        "https://api.groq.com/openai/v1",
        new String[] {"llama-3.3-70b-versatile", "llama-3.1-8b-instant", "openai/gpt-oss-120b"},
        "Very fast. Check the current model list."),
    new Preset("OpenAI", "https://api.openai.com/v1", new String[] {"gpt-4o-mini", "gpt-4o"}, ""),
    new Preset(
        "Together",
        "https://api.together.xyz/v1",
        new String[] {"meta-llama/Llama-3.3-70B-Instruct-Turbo"},
        ""),
    new Preset(
        "Fireworks",
        "https://api.fireworks.ai/inference/v1",
        new String[] {"accounts/fireworks/models/llama-v3p3-70b-instruct"},
        ""),
    new Preset(
        "Ollama (this device or LAN)",
        "http://localhost:11434/v1",
        new String[] {"llama3.1", "qwen2.5:14b"},
        "Use the computer's LAN IP when the model runs on another machine."),
    new Preset("LM Studio (this device or LAN)", "http://localhost:1234/v1", new String[] {"local-model"}, ""),
    new Preset("Custom (OpenAI compatible)", "", new String[] {}, "")
  };

  public static class ChatResult {
    public String content = "";
    public List<ToolCall> toolCalls = new ArrayList<ToolCall>();
    public String warning = "";
  }

  public interface DeltaListener {
    void onDelta(String delta);
  }

  /** Removes trailing slashes and a pasted endpoint suffix. */
  public static String cleanBaseUrl(String raw) {
    if (raw == null) return "";
    String s = raw.trim();
    while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
    if (s.toLowerCase(Locale.ROOT).endsWith("/chat/completions")) {
      s = s.substring(0, s.length() - "/chat/completions".length());
    } else if (s.toLowerCase(Locale.ROOT).endsWith("/models")) {
      s = s.substring(0, s.length() - "/models".length());
    }
    while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
    return s;
  }

  public static String validateBaseUrl(Provider provider) throws ApiException {
    String base = cleanBaseUrl(provider == null ? "" : provider.baseUrl);
    if (base.isEmpty()) throw new ApiException(0, "Add a base URL in Settings first. Example: https://openrouter.ai/api/v1");
    if (!base.startsWith("http://") && !base.startsWith("https://")) {
      throw new ApiException(0, "The base URL must start with http:// or https://");
    }
    return base;
  }

  private static Map<String, String> headersFor(Provider provider, boolean stream) {
    Map<String, String> h = new LinkedHashMap<String, String>();
    h.put("Content-Type", "application/json");
    h.put("Accept", stream ? "text/event-stream" : "application/json");
    h.put("User-Agent", USER_AGENT);
    h.put("Accept-Encoding", "identity");
    String key = provider == null ? "" : provider.apiKey.trim();
    if (!key.isEmpty()) h.put("Authorization", "Bearer " + key);
    String base = provider == null ? "" : provider.baseUrl.toLowerCase(Locale.ROOT);
    if (base.contains("openrouter.ai")) {
      h.put("HTTP-Referer", "https://github.com/justfukkinoff-oss/pro-se-desk");
      h.put("X-Title", "Pro Se Desk");
    }
    return h;
  }

  public static String extractErrorMessage(String raw) {
    String t = raw == null ? "" : raw.trim();
    if (t.isEmpty()) return "";
    try {
      Object parsed = Json.parse(t);
      if (parsed instanceof Map) {
        Map<String, Object> m = Json.obj(parsed);
        Object err = m.get("error");
        if (err instanceof Map) {
          String s = Json.str(Json.obj(err), "message");
          if (!s.isEmpty()) return s;
        }
        if (err instanceof String && !((String) err).trim().isEmpty()) return (String) err;
        String s = Json.str(m, "message");
        if (!s.isEmpty()) return s;
        s = Json.str(m, "detail");
        if (!s.isEmpty()) return s;
      }
    } catch (Exception ignored) {}
    if (t.startsWith("<")) return "The server returned an error page.";
    if (t.length() > 500) return t.substring(0, 500) + "…";
    return t;
  }

  static String friendlyError(int status, String raw, String statusText) {
    String msg = extractErrorMessage(raw);
    if (msg.isEmpty()) msg = statusText == null || statusText.isEmpty() ? "The provider refused the request." : statusText;
    String hint;
    switch (status) {
      case 400: hint = "Check the model name and the provider settings."; break;
      case 401: hint = "Check the API key."; break;
      case 402: hint = "Add credit to the provider account."; break;
      case 403: hint = "The key or account is not allowed to use this resource."; break;
      case 404: hint = "Check the base URL and the model name."; break;
      case 429: hint = "Rate limit or quota reached. Wait, or pick a different model."; break;
      case 500:
      case 502:
      case 503:
      case 504: hint = "The provider had a server error. Try again."; break;
      default: hint = "";
    }
    String out = "HTTP " + status + ": " + msg;
    if (!hint.isEmpty()) {
      String low = msg.toLowerCase(Locale.ROOT);
      boolean alreadyExplains = (status == 401 && (low.contains("api key") || low.contains("api_key") || low.contains("key is")))
          || (status == 429 && (low.contains("rate") || low.contains("quota")))
          || (status == 402 && low.contains("credit"));
      if (!alreadyExplains) out += " " + hint;
    }
    return out;
  }

  public static List<String> listModels(Provider provider) throws ApiException {
    String base = validateBaseUrl(provider);
    String url = base + "/models";
    HttpUtil.Resp r = HttpUtil.request("GET", url, headersFor(provider, false), null, HttpUtil.CONNECT_TIMEOUT_MS, 60000, null);
    if (r.code < 200 || r.code >= 300) throw new ApiException(r.code, friendlyError(r.code, r.body, ""));
    Object parsed;
    try {
      parsed = Json.parse(r.body);
    } catch (Exception e) {
      throw new ApiException(0, "The model list is not JSON. Check the base URL. It must end at /v1 for most providers.");
    }
    List<Object> data = new ArrayList<Object>();
    if (parsed instanceof Map) {
      Map<String, Object> m = Json.obj(parsed);
      data = Json.arr(m.get("data"));
      if (data.isEmpty()) data = Json.arr(m.get("models"));
    } else if (parsed instanceof List) {
      data = Json.arr(parsed);
    }
    TreeSet<String> names = new TreeSet<String>(String.CASE_INSENSITIVE_ORDER);
    for (Object item : data) {
      String id = "";
      if (item instanceof String) {
        id = ((String) item).trim();
      } else if (item instanceof Map) {
        Map<String, Object> m = Json.obj(item);
        id = Json.str(m, "id").trim();
        if (id.isEmpty()) id = Json.str(m, "name").trim();
        if (id.isEmpty()) id = Json.str(m, "model").trim();
      }
      if (!id.isEmpty()) names.add(id);
    }
    return new ArrayList<String>(names);
  }

  public static String testProvider(Provider provider, String model) throws ApiException {
    if (model == null || model.trim().isEmpty()) throw new ApiException(0, "Pick a model first.");
    List<ChatMsg> messages = new ArrayList<ChatMsg>();
    messages.add(new ChatMsg("user", "Reply with the single word: ready"));
    ChatResult res = chat(provider, model.trim(), messages, null, 0.0, false, null, null);
    String text = res.content == null ? "" : res.content.trim();
    if (text.isEmpty()) return "Connected (the endpoint replied with no text).";
    if (text.length() > 80) text = text.substring(0, 80) + "…";
    return text;
  }

  /**
   * Sends a chat request. Streaming is used when no tools are passed and preferStream is true.
   * On a 400 or 422 that names temperature, tools or streaming, it retries without that feature.
   */
  public static ChatResult chat(
      Provider provider,
      String model,
      List<ChatMsg> messages,
      List<ToolDef> tools,
      double temperature,
      boolean preferStream,
      CancelToken token,
      DeltaListener listener)
      throws ApiException {
    if (provider == null) throw new ApiException(0, "No model provider. Open Settings and add one.");
    if (model == null || model.trim().isEmpty()) throw new ApiException(0, "No model selected. Pick a model in Settings or in the chat header.");
    String base = validateBaseUrl(provider);
    Map<String, Object> body = new LinkedHashMap<String, Object>();
    body.put("model", model.trim());
    List<Object> wireMessages = new ArrayList<Object>();
    if (messages != null) for (ChatMsg m : messages) wireMessages.add(m.toApiMap());
    body.put("messages", wireMessages);
    body.put("temperature", Double.valueOf(temperature));
    boolean hasTools = tools != null && !tools.isEmpty();
    if (hasTools) {
      List<Object> wireTools = new ArrayList<Object>();
      for (ToolDef t : tools) wireTools.add(t.toApiMap());
      body.put("tools", wireTools);
      body.put("tool_choice", "auto");
    }
    boolean stream = preferStream && !hasTools;
    if (stream) body.put("stream", Boolean.TRUE);

    for (int attempt = 0; attempt < 6; attempt++) {
      try {
        return attemptChat(base, provider, body, stream, token, listener);
      } catch (ApiException e) {
        if (e.cancelled || (token != null && token.isCancelled())) throw ApiException.cancelled();
        boolean streamStatus = stream && (e.status == 404 || e.status == 405 || e.status == 406 || e.status == 415 || e.status == 501);
        if (e.status != 400 && e.status != 422 && !streamStatus) throw e;
        String low = e.getMessage() == null ? "" : e.getMessage().toLowerCase(Locale.ROOT);
        boolean changed = false;
        if (low.contains("temperature") && body.remove("temperature") != null) changed = true;
        if (low.contains("max_tokens") && body.remove("max_tokens") != null) changed = true;
        if ((low.contains("tool") || low.contains("function")) && body.remove("tools") != null) {
          body.remove("tool_choice");
          changed = true;
        }
        if (low.contains("stream") && stream) {
          stream = false;
          body.remove("stream");
          changed = true;
        }
        if (!changed) throw e;
      }
    }
    throw new ApiException(0, "The provider kept rejecting the request, even after the app simplified it.");
  }

  private static ChatResult attemptChat(
      String base,
      Provider provider,
      Map<String, Object> body,
      boolean stream,
      CancelToken token,
      DeltaListener listener)
      throws ApiException {
    if (token != null && token.isCancelled()) throw ApiException.cancelled();
    String url = base + "/chat/completions";
    String payload = Json.stringify(body);
    HttpURLConnection conn = null;
    try {
      URL u = new URL(url);
      conn = (HttpURLConnection) u.openConnection();
      conn.setRequestMethod("POST");
      conn.setConnectTimeout(HttpUtil.CONNECT_TIMEOUT_MS);
      conn.setReadTimeout(HttpUtil.READ_TIMEOUT_MS);
      conn.setInstanceFollowRedirects(true);
      conn.setUseCaches(false);
      Map<String, String> headers = headersFor(provider, stream);
      for (Map.Entry<String, String> e : headers.entrySet()) conn.setRequestProperty(e.getKey(), e.getValue());
      if (token != null) token.attach(conn);
      byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
      conn.setDoOutput(true);
      conn.setFixedLengthStreamingMode(bytes.length);
      OutputStream os = conn.getOutputStream();
      try {
        os.write(bytes);
        os.flush();
      } finally {
        os.close();
      }
      int code;
      try {
        code = conn.getResponseCode();
      } catch (IOException e) {
        throw HttpUtil.mapNetworkError(url, e, token);
      }
      if (code < 200 || code >= 300) {
        String err = "";
        InputStream es = conn.getErrorStream();
        if (es != null) {
          try { err = HttpUtil.readAll(es); } catch (IOException ignored) {}
        }
        throw new ApiException(code, friendlyError(code, err, ""));
      }
      String ct = conn.getContentType();
      ct = ct == null ? "" : ct.toLowerCase(Locale.ROOT);
      if (stream && !ct.contains("application/json")) {
        InputStream is = conn.getInputStream();
        return ChatStream.read(is, token, listener);
      }
      String raw = HttpUtil.readAll(conn.getInputStream());
      if (stream && (raw.trim().startsWith("data:") || raw.contains("\ndata:"))) {
        return ChatStream.parseSseText(raw, token, listener);
      }
      return ChatStream.parseJson(raw);
    } catch (ApiException e) {
      throw e;
    } catch (IOException e) {
      throw HttpUtil.mapNetworkError(url, e, token);
    } finally {
      if (token != null) token.clear(conn);
      if (conn != null) {
        try { conn.disconnect(); } catch (Exception ignored) {}
      }
    }
  }
}
