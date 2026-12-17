package com.prosedesk.app.core;

import java.net.HttpURLConnection;

/** Lets the UI stop a request that is in flight. */
public class CancelToken {
  private volatile boolean cancelled;
  private HttpURLConnection active;

  public void cancel() {
    cancelled = true;
    HttpURLConnection c;
    synchronized (this) {
      c = active;
    }
    if (c != null) {
      try { c.disconnect(); } catch (Exception ignored) {}
    }
  }

  public boolean isCancelled() {
    return cancelled;
  }

  synchronized void attach(HttpURLConnection c) {
    active = c;
    if (cancelled) {
      try { c.disconnect(); } catch (Exception ignored) {}
    }
  }

  synchronized void clear(HttpURLConnection c) {
    if (active == c) active = null;
  }
}
