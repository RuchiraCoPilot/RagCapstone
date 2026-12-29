package com.ragcapstone.web;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A fixed one-minute window per identity, in this process only (API-35). The window starts at an
 * identity's first request. The map holds at most {@code maxIdentities}; the oldest is dropped.
 */
public class RateLimiter {

  private static final Duration WINDOW = Duration.ofSeconds(60);

  /** The verdict and, when denied, the seconds left in the window. */
  public record Decision(boolean allowed, long retryAfterSeconds) {}

  private static final class Window {
    private final Instant start;
    private int count;

    private Window(Instant start) {
      this.start = start;
    }
  }

  private final int limitPerMinute;
  private final int maxIdentities;
  private final Clock clock;
  private final Map<String, Window> windows = new LinkedHashMap<>();

  public RateLimiter(int limitPerMinute, int maxIdentities, Clock clock) {
    this.limitPerMinute = limitPerMinute;
    this.maxIdentities = maxIdentities;
    this.clock = clock;
  }

  public synchronized Decision tryAcquire(String identity) {
    Instant now = clock.instant();
    Window window = windows.get(identity);
    if (window == null || !now.isBefore(window.start.plus(WINDOW))) {
      windows.remove(identity);
      window = new Window(now);
      windows.put(identity, window);
      evictOldest();
    }
    if (window.count >= limitPerMinute) {
      long left = Duration.between(now, window.start.plus(WINDOW)).toSeconds();
      return new Decision(false, Math.max(1, left));
    }
    window.count++;
    return new Decision(true, 0);
  }

  private void evictOldest() {
    Iterator<String> oldestFirst = windows.keySet().iterator();
    while (windows.size() > maxIdentities && oldestFirst.hasNext()) {
      oldestFirst.next();
      oldestFirst.remove();
    }
  }
}
