package com.ragcapstone.error;

import org.springframework.http.HttpStatus;

/** Too many requests in the current window. */
public class RateLimitedError extends AppError {

  private final long retryAfterSeconds;

  public RateLimitedError(long retryAfterSeconds) {
    super("Too many uploads. Try again later.");
    this.retryAfterSeconds = retryAfterSeconds;
  }

  public long retryAfterSeconds() {
    return retryAfterSeconds;
  }

  @Override
  public HttpStatus status() {
    return HttpStatus.TOO_MANY_REQUESTS;
  }

  @Override
  public String code() {
    return "RATE_LIMITED";
  }
}
