package com.ragcapstone.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragcapstone.support.DocumentFixtures;
import com.ragcapstone.support.IngestIntegrationTest;
import com.ragcapstone.support.MutableClock;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.TestPropertySource;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

@TestPropertySource(properties = "rag.ingest.rate-limit-per-minute=10")
class IngestAuthEndpointTest extends IngestIntegrationTest {

  @TestConfiguration(proxyBeanMethods = false)
  static class ClockConfig {
    @Bean
    @Primary
    MutableClock mutableClock() {
      return new MutableClock(Instant.parse("2026-12-28T00:00:00Z"));
    }
  }

  @Autowired MutableClock clock;
  @LocalServerPort int port;

  @BeforeEach
  void startANewWindow() {
    clock.advance(Duration.ofMinutes(5));
  }

  private ResponseEntity<String> upload(String key, String name) {
    MultiValueMap<String, Object> parts = new LinkedMultiValueMap<>();
    parts.add(
        "file",
        new ByteArrayResource(DocumentFixtures.pdf("Text about gardens.")) {
          @Override
          public String getFilename() {
            return name;
          }
        });
    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.MULTIPART_FORM_DATA);
    if (key != null) {
      headers.set("X-API-Key", key);
    }
    return rest.exchange(
        "/api/ingest", HttpMethod.POST, new HttpEntity<>(parts, headers), String.class);
  }

  @Test
  void oddKeyHeadersGetTheSame401() throws Exception {
    List<String> bodies = new ArrayList<>();
    HttpClient client = HttpClient.newHttpClient();
    for (String key : new String[] {"", "k".repeat(5000), "k\u00e9y\u00fc", TEST_API_KEY + "x"}) {
      HttpResponse<byte[]> response =
          client.send(
              HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/ingest"))
                  .header("X-API-Key", key)
                  .header("Content-Type", "multipart/form-data; boundary=x")
                  .POST(HttpRequest.BodyPublishers.ofString("--x--"))
                  .build(),
              HttpResponse.BodyHandlers.ofByteArray());
      assertThat(response.statusCode()).as("key of length %d", key.length()).isEqualTo(401);
      String body = new String(response.body(), StandardCharsets.UTF_8);
      bodies.add(body.replaceAll("\"requestId\":\"[^\"]*\"", ""));
      assertThat(body).doesNotContain("k".repeat(50)).doesNotContain(TEST_API_KEY);
    }
    assertThat(bodies).allSatisfy(b -> assertThat(b).isEqualTo(bodies.get(0)));
  }

  @Test
  void endpointRejectsWithoutKeyBeforeAnyWork() {
    assertThat(upload(null, "a.pdf").getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    assertThat(upload("wrong", "a.pdf").getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    assertThat(fake.calls()).isZero();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM documents", Integer.class)).isZero();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM ingestion_audit_records", Integer.class))
        .isZero();
  }

  @Test
  void eleventhUploadInAMinuteGets429() {
    for (int i = 0; i < 10; i++) {
      assertThat(upload(TEST_API_KEY, "same.pdf").getStatusCode().is2xxSuccessful()).isTrue();
    }
    ResponseEntity<String> limited = upload(TEST_API_KEY, "same.pdf");
    assertThat(limited.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
    assertThat(limited.getHeaders().getFirst("Retry-After")).isNotBlank();
    clock.advance(Duration.ofSeconds(61));
    assertThat(upload(TEST_API_KEY, "same.pdf").getStatusCode().is2xxSuccessful()).isTrue();
  }
}
