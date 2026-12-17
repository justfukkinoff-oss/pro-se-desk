package com.prosedesk.app.core;

/** An error from a model provider or MCP server. status is 0 for network errors. */
public class ApiException extends Exception {
  public final int status;
  public final boolean cancelled;

  public ApiException(int status, String message, boolean cancelled) {
    super(message == null || message.isEmpty() ? "Request failed." : message);
    this.status = status;
    this.cancelled = cancelled;
  }

  public ApiException(int status, String message) {
    this(status, message, false);
  }

  public static ApiException cancelled() {
    return new ApiException(0, "Stopped.", true);
  }
}
