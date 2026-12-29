package com.ragcapstone.ingest;

import com.google.genai.errors.ApiException;
import com.google.genai.errors.GenAiIOException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.concurrent.TimeoutException;
import org.springframework.ai.retry.TransientAiException;

/** Decides which embedding failures are worth retrying: timeouts, rate limits and 5xx. */
final class TransientFailures {

  private static final int TOO_MANY_REQUESTS = 429;
  private static final int FIRST_SERVER_ERROR = 500;

  private TransientFailures() {}

  static boolean isTransient(Throwable failure) {
    Set<Throwable> visited = Collections.newSetFromMap(new IdentityHashMap<>());
    for (Throwable t = failure; t != null && visited.add(t); t = t.getCause()) {
      if (isTransientType(t)) {
        return true;
      }
    }
    return false;
  }

  private static boolean isTransientType(Throwable t) {
    if (t instanceof ApiException api) {
      return api.code() == TOO_MANY_REQUESTS || api.code() >= FIRST_SERVER_ERROR;
    }
    return t instanceof GenAiIOException
        || t instanceof IOException
        || t instanceof UncheckedIOException
        || t instanceof TimeoutException
        || t instanceof TransientAiException;
  }
}
