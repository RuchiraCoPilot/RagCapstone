package com.ragcapstone;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragcapstone.support.AppModeIntegrationTest;
import com.ragcapstone.support.PgvectorTestDatabase;
import java.time.Duration;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "spring.ai.google.genai.api-key=test-key",
      "spring.ai.google.genai.embedding.api-key=test-key",
      "rag.ingest.api-key=" + AppModeIntegrationTest.TEST_API_KEY,
      "spring.datasource.hikari.connection-timeout=2000"
    })
class ActuatorHealthDownTest {

  /** Its own container, so stopping it does not break the other tests. */
  private static final PgvectorTestDatabase DB = PgvectorTestDatabase.startNew();

  @DynamicPropertySource
  static void database(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", () -> DB.jdbcUrl("rag"));
    registry.add("spring.datasource.username", () -> PgvectorTestDatabase.APP_USER);
    registry.add("spring.datasource.password", () -> PgvectorTestDatabase.APP_PASSWORD);
  }

  @Autowired TestRestTemplate rest;

  @Test
  void healthIsDownWith503WhenDatabaseStops() throws Exception {
    assertThat(rest.getForEntity("/actuator/health", String.class).getStatusCode())
        .isEqualTo(HttpStatus.OK);

    DB.stop();

    Awaitility.await()
        .atMost(Duration.ofSeconds(20))
        .untilAsserted(() -> {
          ResponseEntity<String> response = rest.getForEntity("/actuator/health", String.class);
          assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
          JsonNode body = new ObjectMapper().readTree(response.getBody());
          assertThat(body).isEqualTo(new ObjectMapper().readTree("{\"status\":\"DOWN\"}"));
        });
  }
}
