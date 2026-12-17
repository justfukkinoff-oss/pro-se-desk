package com.prosedesk.app;

import com.prosedesk.app.core.ApiException;
import com.prosedesk.app.core.CancelToken;
import com.prosedesk.app.core.ChatClient;
import com.prosedesk.app.core.ChatMsg;
import com.prosedesk.app.core.Json;
import com.prosedesk.app.core.McpClient;
import com.prosedesk.app.core.McpServer;
import com.prosedesk.app.core.Provider;
import com.prosedesk.app.core.Skills;
import com.prosedesk.app.core.ToolCall;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Runs one chat turn: record search, prompt building, MCP tool loop and streaming. */
final class ChatEngine {
  private ChatEngine() {}

  static final class Outcome {
    String answer;
    List<Object> sources;
    String trace;
  }

  static Outcome run(
      Repo repo,
      Prefs prefs,
      Map<String, Object> caseRec,
      Provider providerUsed,
      String modelUsed,
      String q,
      List<Map<String, Object>> history,
      Skills.Skill skill,
      CancelToken token,
      ChatClient.DeltaListener deltaListener)
      throws ApiException {
    String caseId = Json.str(caseRec, "id");
    List<Map<String, Object>> chunks = repo.listByCase("chunk", caseId);
    List<Map<String, Object>> hits = TextIndex.search(chunks, q, 6);
    boolean includeMemories = prefs.includeMemories();
    List<Map<String, Object>> memories = includeMemories
        ? repo.listByCase("memory", caseId)
        : new ArrayList<Map<String, Object>>();
    List<ChatMsg> base = Prompts.buildMessages(caseRec, hits, memories, includeMemories, history, q, skill);
    StringBuilder trace = new StringBuilder();
    String answer = "";
    boolean usedTools = false;
    List<ChatMsg> convo = null;

    if (prefs.useMcp()) {
      List<McpServer> servers = loadServers(repo);
      if (!servers.isEmpty()) {
        McpTools.Loaded loaded = McpTools.load(servers);
        for (String err : loaded.errors) trace.append("MCP unavailable — ").append(err).append('\n');
        if (!loaded.defs.isEmpty()) {
          usedTools = true;
          convo = new ArrayList<ChatMsg>(base);
          for (int round = 0; round < 3; round++) {
            ChatClient.ChatResult res = ChatClient.chat(providerUsed, modelUsed, convo, loaded.defs, prefs.temperature(), false, token, null);
            if (res.toolCalls == null || res.toolCalls.isEmpty()) {
              answer = res.content == null ? "" : res.content;
              break;
            }
            ChatMsg assistant = new ChatMsg("assistant", res.content == null ? "" : res.content);
            assistant.toolCalls = res.toolCalls;
            convo.add(assistant);
            for (ToolCall call : res.toolCalls) {
              McpTools.ToolRef ref = loaded.byAlias.get(call.name);
              String result = "Tool not found: " + call.name;
              if (ref != null) {
                try {
                  Map<String, Object> args = new LinkedHashMap<String, Object>();
                  String argText = call.arguments == null ? "" : call.arguments.trim();
                  if (!argText.isEmpty()) {
                    Object parsed = Json.parse(argText);
                    if (parsed instanceof Map) args = Json.obj(parsed);
                  }
                  result = McpClient.call(ref.server, ref.toolName, args, token);
                  trace.append("Called ").append(ref.server.name).append(" → ").append(ref.toolName)
                      .append(" (").append(result.length()).append(" chars)\n");
                } catch (ApiException ex) {
                  if (ex.cancelled) throw ex;
                  result = "Tool error: " + ex.getMessage();
                  trace.append("Tool failed: ").append(ref.toolName).append(" — ").append(ex.getMessage()).append('\n');
                } catch (RuntimeException ex) {
                  result = "Tool error: " + (ex.getMessage() == null ? "could not run the tool" : ex.getMessage());
                  trace.append("Tool failed: ").append(ref.toolName).append(" — ").append(result).append('\n');
                }
              }
              String clipped = result.length() > 12000 ? result.substring(0, 12000) : result;
              convo.add(ChatMsg.toolResult(call.id, call.name, clipped));
            }
            if (round == 2) {
              ChatClient.ChatResult fin = ChatClient.chat(providerUsed, modelUsed, convo, null, prefs.temperature(), false, token, null);
              answer = fin.content == null ? "" : fin.content;
            }
          }
          if (answer.trim().isEmpty() && convo != null) {
            ChatClient.ChatResult fin = ChatClient.chat(providerUsed, modelUsed, convo, null, prefs.temperature(), false, token, null);
            answer = fin.content == null ? "" : fin.content;
          }
        }
      }
    }

    if (!usedTools) {
      ChatClient.ChatResult res = ChatClient.chat(providerUsed, modelUsed, base, null, prefs.temperature(), true, token, deltaListener);
      answer = res.content == null ? "" : res.content;
      if (res.warning != null && !res.warning.isEmpty()) trace.append(res.warning).append('\n');
    }

    if (answer.trim().isEmpty()) {
      answer = "The model returned an empty answer. Try again, or pick another model in the model button above.";
    }

    Outcome out = new Outcome();
    out.answer = answer;
    out.trace = trace.toString().trim();
    out.sources = sourcesFor(hits, q);
    return out;
  }

  private static List<McpServer> loadServers(Repo repo) {
    List<McpServer> out = new ArrayList<McpServer>();
    for (Map<String, Object> m : repo.list("server")) out.add(McpServer.fromMap(m));
    return out;
  }

  private static List<Object> sourcesFor(List<Map<String, Object>> hits, String q) {
    List<Object> sources = new ArrayList<Object>();
    Set<String> seen = new HashSet<String>();
    for (Map<String, Object> h : hits) {
      String key = Json.str(h, "docId") + ":" + Json.integer(h, "page", 1);
      if (!seen.add(key)) continue;
      sources.add(Json.map(
          "docId", Json.str(h, "docId"),
          "docName", Json.str(h, "docName", "Document"),
          "page", Integer.valueOf(Json.integer(h, "page", 1)),
          "snippet", TextIndex.snippet(Json.str(h, "text"), q, 200)));
      if (sources.size() >= 4) break;
    }
    return sources;
  }
}
