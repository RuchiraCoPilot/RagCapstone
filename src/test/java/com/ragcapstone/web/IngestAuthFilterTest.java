package com.ragcapstone.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragcapstone.config.IngestProperties;
import com.ragcapstone.support.MutableClock;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.Part;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class IngestAuthFilterTest {

  private static final String KEY = "the-configured-key-0123456789-abcdefgh";
  private static final ObjectMapper JSON = new ObjectMapper();

  private final MutableClock clock = new MutableClock(Instant.parse("2026-12-28T00:00:00Z"));
  private final IngestProperties props =
      new IngestProperties(KEY, "http-upload", 10, 1000, 500, Duration.ofSeconds(120));
  private final IngestAuthFilter filter =
      new IngestAuthFilter(
          props, new RateLimiter(10, 1000, clock), new RateLimiter(10, 1000, clock), JSON);

  private static MockHttpServletRequest request(String ip, String key) {
    MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/ingest");
    request.setRemoteAddr(ip);
    if (key != null) {
      request.addHeader("X-API-Key", key);
    }
    return request;
  }

  private MockHttpServletResponse run(MockHttpServletRequest request) throws Exception {
    MockHttpServletResponse response = new MockHttpServletResponse();
    filter.doFilter(request, response, new MockFilterChain());
    return response;
  }

  @Test
  void missingEmptyAndWrongKeysGetTheSame401() throws Exception {
    String reference = null;
    for (String key : new String[] {null, "", "wrong-key-value-xyz"}) {
      MockHttpServletResponse response = run(request("10.0.0.1", key));
      assertThat(response.getStatus()).isEqualTo(401);
      JsonNode body = JSON.readTree(response.getContentAsString());
      assertThat(body.at("/error/code").asText()).isEqualTo("AUTHENTICATION_REQUIRED");
      if (reference == null) {
        reference = response.getContentAsString();
      }
      assertThat(response.getContentAsString()).isEqualTo(reference);
      assertThat(response.getContentAsString()).doesNotContain("wrong-key-value-xyz");
    }
  }

  @Test
  void rejectionHappensBeforeTheBodyIsRead() throws Exception {
    AtomicBoolean bodyTouched = new AtomicBoolean();
    class WatchedRequest extends MockHttpServletRequest {
      WatchedRequest() {
        super("POST", "/api/ingest");
        setRemoteAddr("10.0.0.2");
      }

      @Override
      public ServletInputStream getInputStream() {
        bodyTouched.set(true);
        return null;
      }

      @Override
      public Collection<Part> getParts() {
        bodyTouched.set(true);
        return null;
      }

      @Override
      public Map<String, String[]> getParameterMap() {
        bodyTouched.set(true);
        return Map.of();
      }
    }
    assertThat(run(new WatchedRequest()).getStatus()).isEqualTo(401);
    for (int i = 0; i < 10; i++) {
      run(request("10.0.0.3", KEY));
    }
    WatchedRequest limited = new WatchedRequest();
    limited.setRemoteAddr("10.0.0.3");
    limited.addHeader("X-API-Key", KEY);
    assertThat(run(limited).getStatus()).isEqualTo(429);
    assertThat(bodyTouched).isFalse();
  }

  @Test
  void eleventhRequestFromOneIpGets429() throws Exception {
    for (int i = 0; i < 10; i++) {
      MockHttpServletRequest request = request("10.0.0.4", KEY);
      request.addHeader("X-Forwarded-For", "203.0.113." + i);
      assertThat(run(request).getStatus()).isEqualTo(200);
    }
    MockHttpServletRequest eleventh = request("10.0.0.4", KEY);
    eleventh.addHeader("X-Forwarded-For", "203.0.113.200");
    MockHttpServletResponse response = run(eleventh);
    assertThat(response.getStatus()).isEqualTo(429);
    assertThat(JSON.readTree(response.getContentAsString()).at("/error/code").asText())
        .isEqualTo("RATE_LIMITED");
    assertThat(response.getHeader("Retry-After")).isEqualTo("60");
  }

  @Test
  void eleventhRequestWithOneKeyFromManyIpsGets429() throws Exception {
    for (int i = 0; i < 10; i++) {
      assertThat(run(request("10.1.0." + i, KEY)).getStatus()).isEqualTo(200);
    }
    assertThat(run(request("10.1.0.99", KEY)).getStatus()).isEqualTo(429);
  }

  @Test
  void wrongKeyAttemptsCountAgainstTheIpLimit() throws Exception {
    for (int i = 0; i < 10; i++) {
      assertThat(run(request("10.0.0.5", "wrong-" + i)).getStatus()).isEqualTo(401);
    }
    assertThat(run(request("10.0.0.5", KEY)).getStatus()).isEqualTo(429);
  }

  @Test
  void validRequestPassesTheChain() throws Exception {
    MockFilterChain chain = new MockFilterChain();
    MockHttpServletResponse response = new MockHttpServletResponse();
    filter.doFilter(request("10.0.0.6", KEY), response, chain);
    assertThat(chain.getRequest()).isNotNull();
    assertThat(response.getStatus()).isEqualTo(200);
  }
}
