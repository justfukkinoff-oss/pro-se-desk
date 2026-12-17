package com.prosedesk.app.core;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Thin wrapper around HttpURLConnection. It uses only JDK classes. */
public final class HttpUtil {
  public static final int CONNECT_TIMEOUT_MS = 20000;
  public static final int READ_TIMEOUT_MS = 180000;

  private HttpUtil() {}

  public static class Resp {
    public int code;
    public String contentType = "";
    public String body = "";
    public Map<String, List<String>> headers;
  }

  public static Resp request(
      String method,
      String url,
      Map<String, String> headers,
      String body,
      int connectMs,
      int readMs,
      CancelToken token)
      throws ApiException {
    if (token != null && token.isCancelled()) throw ApiException.cancelled();
    HttpURLConnection conn = null;
    try {
      URL u = new URL(url);
      conn = (HttpURLConnection) u.openConnection();
      conn.setRequestMethod(method);
      conn.setConnectTimeout(connectMs);
      conn.setReadTimeout(readMs);
      conn.setInstanceFollowRedirects(true);
      conn.setUseCaches(false);
      if (headers != null) {
        for (Map.Entry<String, String> e : headers.entrySet()) {
          if (e.getKey() != null && e.getValue() != null) conn.setRequestProperty(e.getKey(), e.getValue());
        }
      }
      if (token != null) token.attach(conn);
      if (body != null) {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        conn.setDoOutput(true);
        conn.setFixedLengthStreamingMode(bytes.length);
        OutputStream os = conn.getOutputStream();
        try {
          os.write(bytes);
          os.flush();
        } finally {
          os.close();
        }
      }
      int code;
      try {
        code = conn.getResponseCode();
      } catch (IOException e) {
        throw mapNetworkError(url, e, token);
      }
      Resp r = new Resp();
      r.code = code;
      String ct = conn.getContentType();
      r.contentType = ct == null ? "" : ct.toLowerCase(Locale.ROOT);
      r.headers = conn.getHeaderFields();
      InputStream is = code >= 400 ? conn.getErrorStream() : null;
      if (is == null && code < 400) {
        try { is = conn.getInputStream(); } catch (IOException ignored) { is = null; }
      }
      r.body = is == null ? "" : readAll(is);
      return r;
    } catch (ApiException e) {
      throw e;
    } catch (IOException e) {
      throw mapNetworkError(url, e, token);
    } catch (RuntimeException e) {
      throw new ApiException(0, "Request failed: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
    } finally {
      if (token != null) token.clear(conn);
      if (conn != null) {
        try { conn.disconnect(); } catch (Exception ignored) {}
      }
    }
  }

  public static String readAll(InputStream is) throws IOException {
    try {
      ByteArrayOutputStream bos = new ByteArrayOutputStream();
      byte[] buf = new byte[8192];
      int n;
      while ((n = is.read(buf)) != -1) bos.write(buf, 0, n);
      return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    } finally {
      try { is.close(); } catch (Exception ignored) {}
    }
  }

  public static ApiException mapNetworkError(String url, IOException e, CancelToken token) {
    if (token != null && token.isCancelled()) return ApiException.cancelled();
    String host = url;
    try { host = new URL(url).getHost(); } catch (Exception ignored) {}
    if (e instanceof SocketTimeoutException) {
      return new ApiException(0, "Timed out while talking to " + host + ". Check the connection and try again.");
    }
    if (e instanceof UnknownHostException) {
      return new ApiException(0, "Cannot find " + host + ". Check the internet connection and the base URL.");
    }
    String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    return new ApiException(0, "Cannot reach " + host + ": " + message);
  }
}
