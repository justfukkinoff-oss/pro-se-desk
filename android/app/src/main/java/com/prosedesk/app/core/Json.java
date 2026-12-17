package com.prosedesk.app.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Small JSON reader and writer. It has no dependencies, so the same code runs on Android and on a desktop JVM. */
public final class Json {
  private Json() {}

  public static Object parse(String text) {
    if (text == null) throw new IllegalArgumentException("Empty JSON");
    Parser p = new Parser(text);
    Object value = p.value();
    p.ws();
    if (!p.end()) throw new IllegalArgumentException("Bad JSON near position " + p.pos);
    return value;
  }

  public static Map<String, Object> parseObject(String text) {
    Object value = parse(text);
    if (!(value instanceof Map)) throw new IllegalArgumentException("Expected a JSON object");
    return obj(value);
  }

  @SuppressWarnings("unchecked")
  public static Map<String, Object> obj(Object value) {
    if (value instanceof Map) return (Map<String, Object>) value;
    return new LinkedHashMap<String, Object>();
  }

  @SuppressWarnings("unchecked")
  public static List<Object> arr(Object value) {
    if (value instanceof List) return (List<Object>) value;
    return new ArrayList<Object>();
  }

  public static Map<String, Object> obj(Map<String, Object> m, String key) {
    return obj(m == null ? null : m.get(key));
  }

  public static String str(Map<String, Object> m, String key, String def) {
    if (m == null) return def;
    Object v = m.get(key);
    if (v == null) return def;
    if (v instanceof String) return (String) v;
    if (v instanceof Number || v instanceof Boolean) return String.valueOf(v);
    return def;
  }

  public static String str(Map<String, Object> m, String key) {
    return str(m, key, "");
  }

  public static boolean bool(Map<String, Object> m, String key, boolean def) {
    if (m == null) return def;
    Object v = m.get(key);
    if (v instanceof Boolean) return ((Boolean) v).booleanValue();
    if (v instanceof Number) return ((Number) v).doubleValue() != 0;
    if (v instanceof String) {
      String s = ((String) v).trim().toLowerCase();
      return s.equals("true") || s.equals("1") || s.equals("yes");
    }
    return def;
  }

  public static int integer(Map<String, Object> m, String key, int def) {
    if (m == null) return def;
    Object v = m.get(key);
    if (v instanceof Number) return ((Number) v).intValue();
    if (v instanceof String) {
      try { return Integer.parseInt(((String) v).trim()); } catch (Exception ignored) { return def; }
    }
    return def;
  }

  public static long lng(Map<String, Object> m, String key, long def) {
    if (m == null) return def;
    Object v = m.get(key);
    if (v instanceof Number) return ((Number) v).longValue();
    if (v instanceof String) {
      try { return Long.parseLong(((String) v).trim()); } catch (Exception ignored) { return def; }
    }
    return def;
  }

  public static double dbl(Map<String, Object> m, String key, double def) {
    if (m == null) return def;
    Object v = m.get(key);
    if (v instanceof Number) return ((Number) v).doubleValue();
    if (v instanceof String) {
      try { return Double.parseDouble(((String) v).trim()); } catch (Exception ignored) { return def; }
    }
    return def;
  }

  public static Map<String, Object> map(Object... pairs) {
    Map<String, Object> out = new LinkedHashMap<String, Object>();
    for (int i = 0; i + 1 < pairs.length; i += 2) {
      out.put(String.valueOf(pairs[i]), pairs[i + 1]);
    }
    return out;
  }

  public static List<Object> list(Object... items) {
    List<Object> out = new ArrayList<Object>();
    for (Object item : items) out.add(item);
    return out;
  }

  public static String stringify(Object value) {
    StringBuilder sb = new StringBuilder();
    write(sb, value);
    return sb.toString();
  }

  private static void write(StringBuilder sb, Object value) {
    if (value == null) {
      sb.append("null");
    } else if (value instanceof String) {
      quote(sb, (String) value);
    } else if (value instanceof Boolean) {
      sb.append(((Boolean) value).booleanValue() ? "true" : "false");
    } else if (value instanceof Number) {
      double d = ((Number) value).doubleValue();
      if (Double.isNaN(d) || Double.isInfinite(d)) sb.append("null");
      else sb.append(String.valueOf(value));
    } else if (value instanceof Map) {
      sb.append('{');
      boolean first = true;
      for (Object entryObj : ((Map<?, ?>) value).entrySet()) {
        Map.Entry<?, ?> entry = (Map.Entry<?, ?>) entryObj;
        if (!first) sb.append(',');
        first = false;
        quote(sb, String.valueOf(entry.getKey()));
        sb.append(':');
        write(sb, entry.getValue());
      }
      sb.append('}');
    } else if (value instanceof Iterable) {
      sb.append('[');
      boolean first = true;
      for (Object item : (Iterable<?>) value) {
        if (!first) sb.append(',');
        first = false;
        write(sb, item);
      }
      sb.append(']');
    } else {
      quote(sb, String.valueOf(value));
    }
  }

  private static void quote(StringBuilder sb, String s) {
    sb.append('"');
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      switch (c) {
        case '"': sb.append("\\\""); break;
        case '\\': sb.append("\\\\"); break;
        case '\b': sb.append("\\b"); break;
        case '\f': sb.append("\\f"); break;
        case '\n': sb.append("\\n"); break;
        case '\r': sb.append("\\r"); break;
        case '\t': sb.append("\\t"); break;
        default:
          if (c < 0x20) {
            String hex = Integer.toHexString(c);
            sb.append("\\u");
            for (int j = hex.length(); j < 4; j++) sb.append('0');
            sb.append(hex);
          } else {
            sb.append(c);
          }
      }
    }
    sb.append('"');
  }

  private static final class Parser {
    private final String s;
    private final int n;
    int pos;

    Parser(String s) {
      this.s = s;
      this.n = s.length();
    }

    boolean end() { return pos >= n; }

    void ws() {
      while (pos < n && Character.isWhitespace(s.charAt(pos))) pos++;
    }

    IllegalArgumentException err(String message) {
      return new IllegalArgumentException(message + " at position " + pos);
    }

    Object value() {
      ws();
      if (pos >= n) throw err("Unexpected end of JSON");
      char c = s.charAt(pos);
      if (c == '{') return object();
      if (c == '[') return array();
      if (c == '"') return string();
      if (c == 't') { expect("true"); return Boolean.TRUE; }
      if (c == 'f') { expect("false"); return Boolean.FALSE; }
      if (c == 'n') { expect("null"); return null; }
      if (c == '-' || (c >= '0' && c <= '9')) return number();
      throw err("Unexpected character '" + c + "'");
    }

    void expect(String word) {
      if (!s.startsWith(word, pos)) throw err("Expected " + word);
      pos += word.length();
    }

    Map<String, Object> object() {
      Map<String, Object> out = new LinkedHashMap<String, Object>();
      pos++; // {
      ws();
      if (pos < n && s.charAt(pos) == '}') { pos++; return out; }
      while (true) {
        ws();
        if (pos >= n || s.charAt(pos) != '"') throw err("Expected a key");
        String key = string();
        ws();
        if (pos >= n || s.charAt(pos) != ':') throw err("Expected ':'");
        pos++;
        out.put(key, value());
        ws();
        if (pos >= n) throw err("Unclosed object");
        char c = s.charAt(pos++);
        if (c == '}') break;
        if (c != ',') throw err("Expected ',' or '}'");
      }
      return out;
    }

    List<Object> array() {
      List<Object> out = new ArrayList<Object>();
      pos++; // [
      ws();
      if (pos < n && s.charAt(pos) == ']') { pos++; return out; }
      while (true) {
        out.add(value());
        ws();
        if (pos >= n) throw err("Unclosed array");
        char c = s.charAt(pos++);
        if (c == ']') break;
        if (c != ',') throw err("Expected ',' or ']'");
      }
      return out;
    }

    String string() {
      pos++; // opening quote
      StringBuilder sb = new StringBuilder();
      while (true) {
        if (pos >= n) throw err("Unclosed string");
        char c = s.charAt(pos++);
        if (c == '"') break;
        if (c == '\\') {
          if (pos >= n) throw err("Bad escape");
          char e = s.charAt(pos++);
          switch (e) {
            case '"': sb.append('"'); break;
            case '\\': sb.append('\\'); break;
            case '/': sb.append('/'); break;
            case 'b': sb.append('\b'); break;
            case 'f': sb.append('\f'); break;
            case 'n': sb.append('\n'); break;
            case 'r': sb.append('\r'); break;
            case 't': sb.append('\t'); break;
            case 'u':
              if (pos + 4 > n) throw err("Bad unicode escape");
              String hex = s.substring(pos, pos + 4);
              try { sb.append((char) Integer.parseInt(hex, 16)); } catch (NumberFormatException ex) { throw err("Bad unicode escape"); }
              pos += 4;
              break;
            default: throw err("Bad escape");
          }
        } else if (c < 0x20) {
          throw err("Control character in string");
        } else {
          sb.append(c);
        }
      }
      return sb.toString();
    }

    Object number() {
      int start = pos;
      if (s.charAt(pos) == '-') pos++;
      while (pos < n && Character.isDigit(s.charAt(pos))) pos++;
      boolean fractional = false;
      if (pos < n && s.charAt(pos) == '.') {
        fractional = true;
        pos++;
        while (pos < n && Character.isDigit(s.charAt(pos))) pos++;
      }
      if (pos < n && (s.charAt(pos) == 'e' || s.charAt(pos) == 'E')) {
        fractional = true;
        pos++;
        if (pos < n && (s.charAt(pos) == '+' || s.charAt(pos) == '-')) pos++;
        while (pos < n && Character.isDigit(s.charAt(pos))) pos++;
      }
      String raw = s.substring(start, pos);
      if (raw.equals("-") || raw.isEmpty()) throw err("Bad number");
      try {
        if (!fractional) return Long.valueOf(Long.parseLong(raw));
        return Double.valueOf(Double.parseDouble(raw));
      } catch (NumberFormatException ex) {
        throw err("Bad number");
      }
    }
  }
}
