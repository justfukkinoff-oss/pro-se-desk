package com.prosedesk.app;

import com.prosedesk.app.core.Json;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Splits documents into passages and finds the passages that match a question. Runs fully on the device. */
public final class TextIndex {
  private TextIndex() {}

  private static final Set<String> STOP = new HashSet<String>(Arrays.asList(
      "the", "and", "for", "that", "this", "with", "from", "have", "has", "had", "was", "were", "are", "not",
      "but", "you", "your", "his", "her", "its", "our", "their", "they", "them", "then", "than", "into", "onto",
      "about", "what", "when", "where", "which", "who", "whom", "will", "would", "could", "should", "can", "may",
      "might", "must", "been", "being", "does", "did", "doing", "there", "here", "also", "any", "all", "one",
      "two", "out", "per", "via", "under", "over", "after", "before", "between", "during", "within", "such"
  ));

  public static class Piece {
    public final int page;
    public final String text;

    Piece(int page, String text) {
      this.page = page;
      this.text = text;
    }
  }

  public static List<Piece> chunk(String raw) {
    List<Piece> pieces = new ArrayList<Piece>();
    if (raw == null) return pieces;
    String text = raw.replace("\r\n", "\n").replace('\r', '\n').trim();
    if (text.isEmpty()) return pieces;
    String[] pages = text.split("\f", -1);
    for (int p = 0; p < pages.length; p++) {
      int pageNo = p + 1;
      String pageText = pages[p].trim();
      if (pageText.isEmpty()) continue;
      String[] paragraphs = pageText.split("\\n\\s*\\n");
      StringBuilder current = new StringBuilder();
      for (String paraRaw : paragraphs) {
        String para = paraRaw.trim();
        if (para.isEmpty()) continue;
        if (para.length() > 1300) {
          flush(current, pageNo, pieces);
          splitLong(para, pageNo, pieces);
          continue;
        }
        if (current.length() > 0 && current.length() + para.length() + 2 > 1150 && current.length() >= 200) {
          flush(current, pageNo, pieces);
        }
        if (current.length() > 0) current.append("\n\n");
        current.append(para);
        if (current.length() >= 1150) flush(current, pageNo, pieces);
      }
      flush(current, pageNo, pieces);
    }
    return pieces;
  }

  private static void flush(StringBuilder current, int page, List<Piece> out) {
    String text = current.toString().trim();
    current.setLength(0);
    if (text.length() >= 12) out.add(new Piece(page, text));
  }

  private static void splitLong(String para, int page, List<Piece> out) {
    int start = 0;
    int n = para.length();
    while (start < n) {
      int remaining = n - start;
      if (remaining <= 1150) {
        String tail = para.substring(start).trim();
        if (tail.length() >= 12) out.add(new Piece(page, tail));
        break;
      }
      int target = start + 1000;
      int cut = target;
      int newline = para.lastIndexOf('\n', target);
      if (newline <= start + 300) newline = para.lastIndexOf(' ', target);
      if (newline > start + 300) cut = newline;
      if (cut <= start) cut = target;
      String part = para.substring(start, cut).trim();
      if (part.length() >= 12) out.add(new Piece(page, part));
      start = cut;
      while (start < n && Character.isWhitespace(para.charAt(start))) start++;
    }
  }

  public static Set<String> tokenize(String input) {
    Set<String> out = new HashSet<String>();
    if (input == null) return out;
    StringBuilder token = new StringBuilder();
    String lower = input.toLowerCase(Locale.ROOT);
    for (int i = 0; i < lower.length(); i++) {
      char c = lower.charAt(i);
      if (Character.isLetterOrDigit(c)) {
        token.append(c);
      } else {
        addToken(out, token);
      }
    }
    addToken(out, token);
    return out;
  }

  private static void addToken(Set<String> out, StringBuilder token) {
    if (token.length() == 0) return;
    String t = token.toString();
    token.setLength(0);
    if (t.length() < 2) return;
    if (STOP.contains(t)) return;
    out.add(t);
  }

  private static int termFrequency(String haystack, String term) {
    int count = 0;
    int idx = haystack.indexOf(term);
    while (idx != -1 && count < 40) {
      count++;
      idx = haystack.indexOf(term, idx + term.length());
    }
    return count;
  }

  /**
   * Lexical search over chunk maps. Each hit is a shallow copy of the chunk with an added "__score" value.
   */
  public static List<Map<String, Object>> search(List<Map<String, Object>> chunks, String query, int limit) {
    List<Map<String, Object>> hits = new ArrayList<Map<String, Object>>();
    if (chunks == null || chunks.isEmpty() || query == null || query.trim().isEmpty()) return hits;
    Set<String> termSet = tokenize(query);
    List<String> terms = new ArrayList<String>();
    for (String t : termSet) {
      terms.add(t);
      if (terms.size() >= 12) break;
    }
    if (terms.isEmpty()) return hits;
    int n = chunks.size();
    List<String> lowered = new ArrayList<String>(n);
    for (Map<String, Object> chunk : chunks) {
      lowered.add(Json.str(chunk, "text").toLowerCase(Locale.ROOT));
    }
    Map<String, Integer> df = new LinkedHashMap<String, Integer>();
    for (String term : terms) {
      int count = 0;
      for (String text : lowered) if (text.contains(term)) count++;
      df.put(term, Integer.valueOf(count));
    }
    String phrase = query.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    for (int i = 0; i < n; i++) {
      String text = lowered.get(i);
      double score = 0;
      for (String term : terms) {
        int tf = termFrequency(text, term);
        if (tf == 0) continue;
        double idf = Math.log(1.0 + (double) n / (1.0 + df.get(term).intValue()));
        score += (1.0 + Math.log(tf)) * idf;
      }
      if (score == 0) continue;
      if (phrase.length() > 8 && text.contains(phrase)) score += 3.0;
      score = score / Math.sqrt(1.0 + text.length() / 700.0);
      if (score > 0.02) {
        Map<String, Object> copy = new LinkedHashMap<String, Object>(chunks.get(i));
        copy.put("__score", Double.valueOf(score));
        hits.add(copy);
      }
    }
    Collections.sort(hits, new Comparator<Map<String, Object>>() {
      @Override public int compare(Map<String, Object> a, Map<String, Object> b) {
        return Double.compare(Json.dbl(b, "__score", 0), Json.dbl(a, "__score", 0));
      }
    });
    if (hits.size() > limit) return new ArrayList<Map<String, Object>>(hits.subList(0, limit));
    return hits;
  }

  public static String snippet(String text, String query, int len) {
    if (text == null) return "";
    String lower = text.toLowerCase(Locale.ROOT);
    int at = -1;
    for (String term : tokenize(query)) {
      int i = lower.indexOf(term);
      if (i != -1 && (at == -1 || i < at)) at = i;
    }
    if (at == -1) at = 0;
    int start = Math.max(0, at - 60);
    int end = Math.min(text.length(), start + len);
    String cut = text.substring(start, end).replaceAll("\\s+", " ").trim();
    return (start > 0 ? "… " : "") + cut + (end < text.length() ? " …" : "");
  }
}
