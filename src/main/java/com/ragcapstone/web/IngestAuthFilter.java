package com.ragcapstone.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragcapstone.config.IngestProperties;
import com.ragcapstone.error.ErrorResponse;
import com.ragcapstone.error.ErrorResponse.ErrorBody;
import com.ragcapstone.error.ErrorResponse.Meta;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Guards {@code /api/ingest} before the body is read: per-IP limit, then the {@code X-API-Key}
 * check (constant time), then the per-key limit. The connection's address is used and forwarding
 * headers are ignored (API-37). It never echoes anything the client sent.
 */
public class IngestAuthFilter extends OncePerRequestFilter {

  private static final Logger LOG = LoggerFactory.getLogger(IngestAuthFilter.class);

  static final String HEADER = "X-API-Key";
  private static final String UNAUTHORIZED_MESSAGE = "A valid X-API-Key header is required.";
  private static final String RATE_LIMITED_MESSAGE = "Too many uploads. Try again later.";

  private final byte[] configuredDigest;
  private final RateLimiter ipLimiter;
  private final RateLimiter keyLimiter;
  private final ObjectMapper mapper;

  public IngestAuthFilter(
      IngestProperties props, RateLimiter ipLimiter, RateLimiter keyLimiter, ObjectMapper mapper) {
    this.configuredDigest = sha256(props.apiKey());
    this.ipLimiter = ipLimiter;
    this.keyLimiter = keyLimiter;
    this.mapper = mapper;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    RateLimiter.Decision ip = ipLimiter.tryAcquire(request.getRemoteAddr());
    if (!ip.allowed()) {
      rejectRateLimited(response, ip, "ip");
      return;
    }
    byte[] presented = sha256(request.getHeader(HEADER) == null ? "" : request.getHeader(HEADER));
    if (!MessageDigest.isEqual(presented, configuredDigest)) {
      LOG.warn("Upload rejected: missing or wrong API key");
      write(response, 401, "AUTHENTICATION_REQUIRED", UNAUTHORIZED_MESSAGE);
      return;
    }
    RateLimiter.Decision key = keyLimiter.tryAcquire(HexFormat.of().formatHex(presented));
    if (!key.allowed()) {
      rejectRateLimited(response, key, "key");
      return;
    }
    chain.doFilter(request, response);
  }

  private void rejectRateLimited(
      HttpServletResponse response, RateLimiter.Decision decision, String scope)
      throws IOException {
    LOG.warn("Upload rejected: rate limit reached scope={}", scope);
    response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(decision.retryAfterSeconds()));
    write(response, 429, "RATE_LIMITED", RATE_LIMITED_MESSAGE);
  }

  private void write(HttpServletResponse response, int status, String code, String message)
      throws IOException {
    response.setStatus(status);
    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    response.setCharacterEncoding(StandardCharsets.UTF_8.name());
    mapper.writeValue(
        response.getOutputStream(),
        new ErrorResponse(
            new ErrorBody(code, message, null), new Meta(MDC.get(RequestIdFilter.MDC_KEY))));
  }

  private static byte[] sha256(String value) {
    try {
      return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is not available", e);
    }
  }
}
