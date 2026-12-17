package com.prosedesk.app;

import com.prosedesk.app.core.ChatMsg;
import com.prosedesk.app.core.Json;
import com.prosedesk.app.core.Skills;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** Builds the system prompt and chat messages sent to the model. */
public final class Prompts {
  private Prompts() {}

  public static final String NOT_LEGAL_ADVICE =
      "This app is not a lawyer and does not give legal advice. Check every citation, deadline and rule yourself.";

  private static final String BASE_SYSTEM =
      "You are the case assistant in Pro Se Desk, a private record system for a self-represented litigant.\n\n"
          + "How you work:\n"
          + "- Use only the case records, documents and memories given to you. Do not invent facts, quotations, docket entries or page numbers.\n"
          + "- Every factual claim about this case must cite its source as [Doc: name, p. N]. If the records do not contain the answer, say so plainly.\n"
          + "- Never invent a case citation, statute or rule. When the user's documents contain an authority, quote it from the document. When you are unsure, say \"verify this against the real opinion\" and name what to check.\n"
          + "- You are not a lawyer and you do not give legal advice. Help the user organize records, draft their own papers in plain language, and find what the record supports.\n"
          + "- Deadlines: repeat the date the record gives and mark clearly that the court's rules and orders control.\n"
          + "- Write in plain English. Short sentences. Active voice.\n"
          + "- " + NOT_LEGAL_ADVICE;

  public static String caseHeader(Map<String, Object> c) {
    if (c == null) return "CASE: (general chat with no case selected)";
    StringBuilder sb = new StringBuilder();
    sb.append("CASE: ").append(Json.str(c, "title", "Untitled case"));
    sb.append("\nCourt: ").append(orUnknown(Json.str(c, "court")))
        .append(" | No.: ").append(orUnknown(Json.str(c, "caseNumber")))
        .append(" | Type: ").append(Ui.caseTypeLabel(Json.str(c, "caseType")));
    String judge = Json.str(c, "judge");
    if (!judge.isEmpty()) sb.append("\nJudge: ").append(judge);
    String parties = partiesLine(c);
    if (!parties.isEmpty()) sb.append("\nParties: ").append(parties);
    String custody = Json.str(c, "custody");
    if (!custody.isEmpty()) sb.append("\nCustody: ").append(custody);
    String summary = Json.str(c, "summary");
    if (!summary.isEmpty()) sb.append("\nSummary: ").append(summary);
    return sb.toString();
  }

  private static String orUnknown(String s) {
    return s == null || s.trim().isEmpty() ? "unknown" : s;
  }

  public static String partiesLine(Map<String, Object> c) {
    List<Object> parties = Json.arr(c == null ? null : c.get("parties"));
    StringBuilder sb = new StringBuilder();
    for (Object item : parties) {
      Map<String, Object> p = Json.obj(item);
      String role = Json.str(p, "role").trim();
      String name = Json.str(p, "name").trim();
      if (name.isEmpty()) continue;
      if (sb.length() > 0) sb.append("; ");
      sb.append(role.isEmpty() ? "Party" : role).append(' ').append(name);
    }
    return sb.toString();
  }

  public static String contextBlock(List<Map<String, Object>> hits) {
    if (hits == null || hits.isEmpty()) return "No matching passages were found in the case documents.";
    StringBuilder sb = new StringBuilder();
    int index = 0;
    for (Map<String, Object> h : hits) {
      String text = Json.str(h, "text");
      if (text.trim().isEmpty()) continue;
      index++;
      if (sb.length() > 0) sb.append("\n\n");
      sb.append("--- PASSAGE ").append(index)
          .append(" [Doc: ").append(Json.str(h, "docName", "Document"))
          .append(", p. ").append(Json.integer(h, "page", 1)).append("]\n");
      sb.append(text.length() > 2200 ? text.substring(0, 2200) : text);
    }
    return sb.length() == 0 ? "No matching passages were found in the case documents." : sb.toString();
  }

  public static String memoryBlock(List<Map<String, Object>> memories) {
    if (memories == null || memories.isEmpty()) return "";
    List<Map<String, Object>> sorted = new ArrayList<Map<String, Object>>(memories);
    Collections.sort(sorted, new Comparator<Map<String, Object>>() {
      @Override public int compare(Map<String, Object> a, Map<String, Object> b) {
        int ia = Json.integer(a, "importance", 3);
        int ib = Json.integer(b, "importance", 3);
        if (ia != ib) return ib - ia;
        return Long.compare(Json.lng(b, "createdAt", 0), Json.lng(a, "createdAt", 0));
      }
    });
    StringBuilder sb = new StringBuilder();
    int count = 0;
    for (Map<String, Object> m : sorted) {
      String text = Json.str(m, "text").trim();
      if (text.isEmpty()) continue;
      if (sb.length() > 0) sb.append('\n');
      sb.append("- (").append(Json.str(m, "kind", "fact")).append(", ")
          .append(Json.integer(m, "importance", 3)).append("/5) ").append(text);
      count++;
      if (count >= 40) break;
    }
    return sb.toString();
  }

  public static String buildSystem(
      Map<String, Object> caseRec,
      List<Map<String, Object>> hits,
      List<Map<String, Object>> memories,
      boolean includeMemories,
      Skills.Skill skill) {
    StringBuilder sb = new StringBuilder();
    sb.append(BASE_SYSTEM);
    sb.append("\n\n").append(caseHeader(caseRec));
    if (includeMemories) {
      String mem = memoryBlock(memories);
      if (!mem.isEmpty()) sb.append("\n\nLONG-TERM CASE MEMORY (facts you already learned):\n").append(mem);
    }
    sb.append("\n\nRETRIEVED RECORD PASSAGES:\n").append(contextBlock(hits));
    if (skill != null) sb.append("\n\nSKILL INSTRUCTIONS:\n").append(skill.system);
    return sb.toString();
  }

  public static List<ChatMsg> buildMessages(
      Map<String, Object> caseRec,
      List<Map<String, Object>> hits,
      List<Map<String, Object>> memories,
      boolean includeMemories,
      List<Map<String, Object>> history,
      String question,
      Skills.Skill skill) {
    List<ChatMsg> out = new ArrayList<ChatMsg>();
    out.add(new ChatMsg("system", buildSystem(caseRec, hits, memories, includeMemories, skill)));
    if (history != null) {
      List<ChatMsg> turns = new ArrayList<ChatMsg>();
      for (Map<String, Object> m : history) {
        String role = Json.str(m, "role");
        String content = Json.str(m, "content");
        if (content.trim().isEmpty()) continue;
        if (!role.equals("user") && !role.equals("assistant")) continue;
        turns.add(new ChatMsg(role, content));
      }
      int start = Math.max(0, turns.size() - 10);
      for (int i = start; i < turns.size(); i++) out.add(turns.get(i));
    }
    out.add(new ChatMsg("user", question));
    return out;
  }
}
