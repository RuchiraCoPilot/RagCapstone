package com.ragcapstone.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragcapstone.support.MutableClock;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class RateLimiterTest {

  private final MutableClock clock = new MutableClock(Instant.parse("2026-12-28T00:00:00Z"));

  @Test
  void allowsTheLimitThenRejectsWithRetryAfter() {
    RateLimiter limiter = new RateLimiter(3, 100, clock);
    for (int i = 0; i < 3; i++) {
      assertThat(limiter.tryAcquire("a").allowed()).isTrue();
    }
    RateLimiter.Decision denied = limiter.tryAcquire("a");
    assertThat(denied.allowed()).isFalse();
    assertThat(denied.retryAfterSeconds()).isEqualTo(60);
    clock.advance(Duration.ofSeconds(20));
    assertThat(limiter.tryAcquire("a").retryAfterSeconds()).isEqualTo(40);
  }

  @Test
  void windowResetsAfterSixtySeconds() {
    RateLimiter limiter = new RateLimiter(1, 100, clock);
    assertThat(limiter.tryAcquire("a").allowed()).isTrue();
    assertThat(limiter.tryAcquire("a").allowed()).isFalse();
    clock.advance(Duration.ofSeconds(60));
    assertThat(limiter.tryAcquire("a").allowed()).isTrue();
  }

  @Test
  void identitiesAreIndependent() {
    RateLimiter limiter = new RateLimiter(1, 100, clock);
    assertThat(limiter.tryAcquire("a").allowed()).isTrue();
    assertThat(limiter.tryAcquire("a").allowed()).isFalse();
    assertThat(limiter.tryAcquire("b").allowed()).isTrue();
  }

  @Test
  void mapStaysBoundedAndEvictedIdentitiesGetAFreshWindow() {
    RateLimiter limiter = new RateLimiter(1, 2, clock);
    assertThat(limiter.tryAcquire("a").allowed()).isTrue();
    assertThat(limiter.tryAcquire("b").allowed()).isTrue();
    assertThat(limiter.tryAcquire("c").allowed()).isTrue(); // evicts "a", the oldest
    assertThat(limiter.tryAcquire("b").allowed()).isFalse(); // still remembered
    assertThat(limiter.tryAcquire("a").allowed()).isTrue(); // forgotten: a fresh window
  }
}
