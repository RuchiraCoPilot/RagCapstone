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
      "spring.ai.google.genai.embedding.api-key=test-key"
    })
public abstract class AppModeIntegrationTest {

  @Autowired protected TestRestTemplate rest;

  @DynamicPropertySource
  static void database(DynamicPropertyRegistry registry) {
    PgvectorTestDatabase db = PgvectorTestDatabase.shared();
    registry.add("spring.datasource.url", () -> db.jdbcUrl("rag"));
    registry.add("spring.datasource.username", () -> PgvectorTestDatabase.APP_USER);
    registry.add("spring.datasource.password", () -> PgvectorTestDatabase.APP_PASSWORD);
  }
}
