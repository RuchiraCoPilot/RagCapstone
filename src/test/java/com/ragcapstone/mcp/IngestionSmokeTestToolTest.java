package com.ragcapstone.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragcapstone.config.McpProperties;
import com.ragcapstone.ingestion.DocumentProcessingService;
import com.ragcapstone.support.IngestIntegrationTest;
import com.ragcapstone.support.PgvectorTestDatabase;
import com.zaxxer.hikari.HikariDataSource;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

class IngestionSmokeTestToolTest extends IngestIntegrationTest {

  private static final ObjectMapper JSON = new ObjectMapper();
  private static HikariDataSource readonlyPool;

  @Autowired DocumentProcessingService processing;
  @LocalServerPort int port;

  @AfterAll
  static void closePool() {
    if (readonlyPool != null) {
      readonlyPool.close();
    }
  }

  private static SmokeTestStoreReader realReader() {
    if (readonlyPool == null) {
      readonlyPool = new HikariDataSource();
      readonlyPool.setJdbcUrl(PgvectorTestDatabase.shared().jdbcUrl("rag"));
      readonlyPool.setUsername(PgvectorTestDatabase.READONLY_USER);
      readonlyPool.setPassword(PgvectorTestDatabase.READONLY_PASSWORD);
    }
    return new JdbcSmokeTestStoreReader(new JdbcTemplate(readonlyPool));
  }

  private IngestionSmokeTestTool tool(String baseUrl, String key, SmokeTestStoreReader reader) {
    return new IngestionSmokeTestTool(
        processing, new McpProperties(baseUrl, Duration.ofSeconds(120), key), reader);
  }

  private IngestionSmokeTestTool toolForTheApp(String key) {
    return tool("http://127.0.0.1:" + port, key, realReader());
  }

  private static String json(SmokeTestResult result) throws Exception {
    return JSON.writeValueAsString(result);
  }

  @Test
  void passesAgainstTheRunningApp() throws Exception {
    SmokeTestResult result = toolForTheApp(TEST_API_KEY).runIngestionTest();
    assertThat(result.error()).isNull();
    assertThat(result.passed()).isTrue();
    assertThat(result.checks()).hasSize(5).allSatisfy(c -> assertThat(c.passed()).isTrue());
    assertThat(result.documentName()).isEqualTo("ragcapstone-smoke-test.pdf");
    assertThat(UUID.fromString(result.documentId())).isNotNull();
    assertThat(result.expectedChunkCount()).isGreaterThan(1);
    assertThat(result.responseChunkCount()).isEqualTo(result.expectedChunkCount());
    assertThat(result.storedChunkCount()).isEqualTo(result.expectedChunkCount());
    assertThat(result.latencyMs()).isGreaterThanOrEqualTo(0);
    assertThat(json(result)).doesNotContain(TEST_API_KEY);
  }

  @Test
  void failsCleanlyWhenTheAppIsDown() throws Exception {
    SmokeTestResult result =
        tool("http://127.0.0.1:1", TEST_API_KEY, realReader()).runIngestionTest();
    assertThat(result.passed()).isFalse();
    assertThat(result.error()).isEqualTo("app not reachable at 127.0.0.1:1");
    assertThat(json(result)).doesNotContain(TEST_API_KEY);
  }

  @Test
  void failsWhenTheKeyIsMissingOrWrong() throws Exception {
    SmokeTestResult missing = toolForTheApp(null).runIngestionTest();
    assertThat(missing.passed()).isFalse();
    assertThat(missing.error()).isEqualTo("RAG_API_KEY is not set");
    SmokeTestResult blank = toolForTheApp("").runIngestionTest();
    assertThat(blank.error()).isEqualTo("RAG_API_KEY is not set");
    String wrongKey = "wrong-key-0123456789-0123456789-0123456789";
    SmokeTestResult wrong = toolForTheApp(wrongKey).runIngestionTest();
    assertThat(wrong.passed()).isFalse();
    assertThat(wrong.error()).isEqualTo("AUTHENTICATION_REQUIRED");
    assertThat(json(wrong)).doesNotContain(wrongKey);
    assertThat(json(missing)).doesNotContain(TEST_API_KEY);
  }

  @Test
  void failsWhenTheStoredCountIsTamperedWith() throws Exception {
    SmokeTestStoreReader real = realReader();
    SmokeTestStoreReader tampered =
        new SmokeTestStoreReader() {
          @Override
          public int storedChunkCount(UUID documentId) {
            return real.storedChunkCount(documentId) - 1;
          }

          @Override
          public int chunksWith768Dimensions(UUID documentId) {
            return real.chunksWith768Dimensions(documentId);
          }
        };
    SmokeTestResult result =
        tool("http://127.0.0.1:" + port, TEST_API_KEY, tampered).runIngestionTest();
    assertThat(result.passed()).isFalse();
    assertThat(result.checks())
        .anySatisfy(c -> {
          assertThat(c.name()).isEqualTo("stored rows = expected");
          assertThat(c.passed()).isFalse();
        });
  }
}
