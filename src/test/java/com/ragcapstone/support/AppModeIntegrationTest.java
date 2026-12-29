package com.ragcapstone.support;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Base for tests that run the whole application against the shared pgvector container. */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "spring.ai.google.genai.api-key=test-key",
      "spring.ai.google.genai.embedding.api-key=test-key",
      "rag.ingest.api-key=" + AppModeIntegrationTest.TEST_API_KEY
    })
public abstract class AppModeIntegrationTest {

  /** The upload API key every app-mode test context uses (40 obviously fake characters). */
  public static final String TEST_API_KEY = "test-api-key-0123456789-0123456789-abcd";

  @Autowired protected TestRestTemplate rest;

  @DynamicPropertySource
  static void database(DynamicPropertyRegistry registry) {
    PgvectorTestDatabase db = PgvectorTestDatabase.shared();
    registry.add("spring.datasource.url", () -> db.jdbcUrl("rag"));
    registry.add("spring.datasource.username", () -> PgvectorTestDatabase.APP_USER);
    registry.add("spring.datasource.password", () -> PgvectorTestDatabase.APP_PASSWORD);
    // Many cached contexts share one container: keep each pool small.
    registry.add("spring.datasource.hikari.maximum-pool-size", () -> "4");
    registry.add("spring.datasource.hikari.minimum-idle", () -> "1");
  }
}
