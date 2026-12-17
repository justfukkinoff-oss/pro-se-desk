package com.prosedesk.app.core;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Parses streamed SSE replies and regular JSON replies from OpenAI-compatible providers. */
final class ChatStream {
  private ChatStream() {}

  static ChatClient.ChatResult read(InputStream is, CancelToken token, ChatClient.DeltaListener listener) throws ApiException {
    BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
    StringBuilder content = new StringBuilder();
    Map<Integer, ToolCall> toolCalls = new TreeMap<Integer, ToolCall>();
    StringBuilder eventData = new StringBuilder();
    StringBuilder rawJson = new StringBuilder();
    boolean sawSse = false;
    try {
      String line;
      while ((line = br.readLine()) != null) {
        if (token != null && token.isCancelled()) throw ApiException.cancelled();
        if (line.isEmpty()) {
          if (eventData.length() > 0) {
            processSsePayload(eventData.toString(), content, toolCalls, listener);
            eventData.setLength(0);
          }
          continue;
        }
        if (line.startsWith("data:")) {
          sawSse = true;
          String d = line.substring(5);
          if (d.startsWith(" ")) d = d.substring(1);
          if (eventData.length() > 0) eventData.append('\n');
          eventData.append(d);
          String trimmed = eventData.toString().trim();
          if (trimmed.equals("[DONE]")) {
            eventData.setLength(0);
            break;
          }
          // Most providers put one JSON object on one data line. Process it now in case blank lines are missing.
          if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
            Object parsed = tryParse(trimmed);
            if (parsed != null) {
              handleStreamObject(parsed, content, toolCalls, listener);
              eventData.setLength(0);
            }
          }
          continue;
        }
        if (line.startsWith(":") || line.startsWith("event:") || line.startsWith("id:") || line.startsWith("retry:")) continue;
        if (!sawSse) rawJson.append(line).append('\n');
      }
      if (eventData.length() > 0) {
        String trimmed = eventData.toString().trim();
        if (!trimmed.equals("[DONE]")) processSsePayload(trimmed, content, toolCalls, listener);
      }
    } catch (ApiException e) {
      throw e;
    } catch (IOException e) {
      if (token != null && token.isCancelled()) throw ApiException.cancelled();
      if (content.length() > 0 || !toolCalls.isEmpty()) {
        ChatClient.ChatResult partial = buildStreamResult(content, toolCalls);
        partial.warning = "The stream ended early: " + (e.getMessage() == null ? "connection closed" : e.getMessage());
        return partial;
      }
      throw new ApiException(0, "The connection dropped while waiting for the reply: " + (e.getMessage() == null ? "unknown error" : e.getMessage()));
    } finally {
      try { br.close(); } catch (Exception ignored) {}
    }
    if (!sawSse && content.length() == 0 && toolCalls.isEmpty() && rawJson.length() > 0) {
      return parseJson(rawJson.toString());
    }
    return buildStreamResult(content, toolCalls);
  }

  static ChatClient.ChatResult parseSseText(String raw, CancelToken token, ChatClient.DeltaListener listener) throws ApiException {
    StringBuilder content = new StringBuilder();
    Map<Integer, ToolCall> toolCalls = new TreeMap<Integer, ToolCall>();
    StringBuilder eventData = new StringBuilder();
    String[] lines = raw.split("\r?\n");
    for (String line : lines) {
      if (token != null && token.isCancelled()) throw ApiException.cancelled();
      if (line.isEmpty()) {
        if (eventData.length() > 0) {
          processSsePayload(eventData.toString(), content, toolCalls, listener);
          eventData.setLength(0);
        }
        continue;
      }
      if (line.startsWith("data:")) {
        String d = line.substring(5);
        if (d.startsWith(" ")) d = d.substring(1);
        if (eventData.length() > 0) eventData.append('\n');
        eventData.append(d);
        String trimmed = eventData.toString().trim();
        if (trimmed.equals("[DONE]")) {
          eventData.setLength(0);
          break;
        }
        if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
          Object parsed = tryParse(trimmed);
          if (parsed != null) {
            handleStreamObject(parsed, content, toolCalls, listener);
            eventData.setLength(0);
          }
        }
      }
    }
    if (eventData.length() > 0) {
      String trimmed = eventData.toString().trim();
      if (!trimmed.equals("[DONE]")) processSsePayload(trimmed, content, toolCalls, listener);
    }
    return buildStreamResult(content, toolCalls);
  }

  private static Object tryParse(String text) {
    try { return Json.parse(text); } catch (Exception e) { return null; }
  }

  private static void processSsePayload(
      String payload,
      StringBuilder content,
      Map<Integer, ToolCall> toolCalls,
      ChatClient.DeltaListener listener)
      throws ApiException {
    String t = payload.trim();
    if (t.isEmpty() || t.equals("[DONE]")) return;
    Object parsed = tryParse(t);
    if (parsed == null) return;
    handleStreamObject(parsed, content, toolCalls, listener);
  }

  private static void handleStreamObject(
      Object parsed,
      StringBuilder content,
      Map<Integer, ToolCall> toolCalls,
      ChatClient.DeltaListener listener)
      throws ApiException {
    if (!(parsed instanceof Map)) return;
    Map<String, Object> m = Json.obj(parsed);
    Object err = m.get("error");
    if (err != null) {
      String msg = ChatClient.extractErrorMessage(Json.stringify(m));
      throw new ApiException(0, msg.isEmpty() ? "The provider sent an error in the reply stream." : msg);
    }
    List<Object> choices = Json.arr(m.get("choices"));
    if (choices.isEmpty()) return;
    Map<String, Object> choice = Json.obj(choices.get(0));
    Map<String, Object> delta = Json.obj(choice.get("delta"));
    if (delta.isEmpty()) delta = Json.obj(choice.get("message"));
    if (delta.isEmpty()) {
      // Legacy text completion stream.
      String text = extractContent(choice.get("text"));
      if (!text.isEmpty()) {
        content.append(text);
        if (listener != null) listener.onDelta(text);
      }
      return;
    }
    String piece = extractContent(delta.get("content"));
    if (piece.isEmpty() && delta.get("content") == null) piece = extractContent(choice.get("text"));
    if (!piece.isEmpty()) {
      content.append(piece);
      if (listener != null) listener.onDelta(piece);
    }
    List<Object> tcs = Json.arr(delta.get("tool_calls"));
    for (int i = 0; i < tcs.size(); i++) {
      Map<String, Object> tc = Json.obj(tcs.get(i));
      int idx = Json.integer(tc, "index", i);
      ToolCall call = toolCalls.get(Integer.valueOf(idx));
      if (call == null) {
        call = new ToolCall("", "", "");
        toolCalls.put(Integer.valueOf(idx), call);
      }
      String id = Json.str(tc, "id");
      if (!id.isEmpty()) call.id = id;
      Map<String, Object> fn = Json.obj(tc.get("function"));
      String name = Json.str(fn, "name");
      if (!name.isEmpty()) call.name += name;
      Object args = fn.get("arguments");
      if (args instanceof String) {
        call.arguments += (String) args;
      } else if (args instanceof Map) {
        call.arguments = Json.stringify(args);
      }
    }
  }

  private static ChatClient.ChatResult buildStreamResult(StringBuilder content, Map<Integer, ToolCall> toolCalls) {
    ChatClient.ChatResult out = new ChatClient.ChatResult();
    out.content = content.toString();
    int n = 0;
    for (ToolCall call : toolCalls.values()) {
      if (call.name == null || call.name.trim().isEmpty()) continue;
      if (call.id == null || call.id.isEmpty()) call.id = "call_stream_" + n;
      if (call.arguments == null || call.arguments.trim().isEmpty()) call.arguments = "{}";
      out.toolCalls.add(call);
      n++;
    }
    return out;
  }

  static ChatClient.ChatResult parseJson(String raw) throws ApiException {
    String t = raw == null ? "" : raw.trim();
    if (t.isEmpty()) throw new ApiException(0, "The provider returned an empty reply.");
    Map<String, Object> m;
    try {
      Object parsed = Json.parse(t);
      if (!(parsed instanceof Map)) throw new IllegalArgumentException("Not an object");
      m = Json.obj(parsed);
    } catch (Exception e) {
      String preview = t.length() > 240 ? t.substring(0, 240) + "…" : t;
      throw new ApiException(0, "The provider returned a reply that is not JSON: " + preview);
    }
    if (m.get("error") != null) {
      String msg = ChatClient.extractErrorMessage(t);
      throw new ApiException(0, msg.isEmpty() ? "The provider sent an error." : msg);
    }
    List<Object> choices = Json.arr(m.get("choices"));
    if (choices.isEmpty()) {
      String msg = Json.str(m, "message");
      if (msg.isEmpty()) msg = "The provider returned no answer choices.";
      throw new ApiException(0, msg);
    }
    Map<String, Object> choice = Json.obj(choices.get(0));
    Map<String, Object> message = Json.obj(choice.get("message"));
    ChatClient.ChatResult out = new ChatClient.ChatResult();
    if (!message.isEmpty()) {
      out.content = extractContent(message.get("content"));
      out.toolCalls = parseToolCalls(message);
    } else {
      out.content = extractContent(choice.get("text"));
    }
    return out;
  }

  private static List<ToolCall> parseToolCalls(Map<String, Object> message) {
    List<ToolCall> out = new ArrayList<ToolCall>();
    List<Object> tcs = Json.arr(message.get("tool_calls"));
    int i = 0;
    for (Object item : tcs) {
      Map<String, Object> tc = Json.obj(item);
      Map<String, Object> fn = Json.obj(tc.get("function"));
      String name = Json.str(fn, "name");
      if (name.isEmpty()) continue;
      String id = Json.str(tc, "id");
      if (id.isEmpty()) id = "call_" + i;
      Object args = fn.get("arguments");
      String argText;
      if (args instanceof String) argText = (String) args;
      else if (args instanceof Map) argText = Json.stringify(args);
      else argText = "";
      out.add(new ToolCall(id, name, argText.trim().isEmpty() ? "{}" : argText));
      i++;
    }
    if (out.isEmpty() && message.get("function_call") instanceof Map) {
      Map<String, Object> fn = Json.obj(message.get("function_call"));
      String name = Json.str(fn, "name");
      if (!name.isEmpty()) {
        Object args = fn.get("arguments");
        String argText = args instanceof String ? (String) args : (args instanceof Map ? Json.stringify(args) : "{}");
        out.add(new ToolCall("call_fn_0", name, argText.trim().isEmpty() ? "{}" : argText));
      }
    }
    return out;
  }

  /** Content can be a string or a list of content parts, depending on the provider. */
  static String extractContent(Object content) {
    if (content == null) return "";
    if (content instanceof String) return (String) content;
    if (content instanceof List) {
      StringBuilder sb = new StringBuilder();
      for (Object item : Json.arr(content)) {
        if (item instanceof String) {
          sb.append((String) item);
        } else if (item instanceof Map) {
          Map<String, Object> part = Json.obj(item);
          Object text = part.get("text");
          if (text instanceof String) sb.append((String) text);
          else if (text instanceof Map) {
            String value = Json.str(Json.obj(text), "value");
            if (!value.isEmpty()) sb.append(value);
          } else {
            String s = Json.str(part, "content");
            if (!s.isEmpty()) sb.append(s);
          }
        }
      }
      return sb.toString();
    }
    if (content instanceof Map) {
      Map<String, Object> part = Json.obj(content);
      Object text = part.get("text");
      if (text instanceof String) return (String) text;
      return Json.str(part, "value");
    }
    return "";
  }
}
