package com.ragcapstone.config;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.net.InetAddress;
import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Settings of the MCP tool that calls the running app; the app must be on this machine. */
@Validated
@ConfigurationProperties(prefix = "rag.mcp")
public record McpProperties(
    @NotBlank String appBaseUrl, @NotNull Duration smokeTestTimeout, String apiKey) {

  @AssertTrue(message = "rag.mcp.app-base-url must point to a loopback address")
  boolean isLoopbackBaseUrl() {
    if (appBaseUrl == null || appBaseUrl.isBlank()) {
      return true;
    }
    try {
      String host = URI.create(appBaseUrl).getHost();
      return host != null && InetAddress.getByName(host).isLoopbackAddress();
    } catch (IllegalArgumentException | java.net.UnknownHostException e) {
      return false;
    }
  }
}
