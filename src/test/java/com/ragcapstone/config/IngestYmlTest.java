package com.ragcapstone.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

class IngestYmlTest {

  private static PropertySource<?> yml() throws IOException {
    List<PropertySource<?>> docs =
        new YamlPropertySourceLoader()
            .load("application", new ClassPathResource("application.yml"));
    return docs.get(0);
  }

  @Test
  void documentedValuesArePresent() throws IOException {
    PropertySource<?> p = yml();
    assertThat(p.getProperty("spring.servlet.multipart.max-file-size")).isEqualTo("20MB");
    assertThat(p.getProperty("spring.servlet.multipart.max-request-size")).isEqualTo("21MB");
    assertThat(p.getProperty("spring.ai.vectorstore.pgvector.table-name"))
        .isEqualTo("document_chunks");
    assertThat(p.getProperty("spring.ai.vectorstore.pgvector.index-type")).isEqualTo("HNSW");
    assertThat(p.getProperty("spring.ai.vectorstore.pgvector.distance-type"))
        .isEqualTo("COSINE_DISTANCE");
    assertThat(p.getProperty("spring.ai.vectorstore.pgvector.dimensions")).isEqualTo(768);
    assertThat(p.getProperty("spring.ai.vectorstore.pgvector.initialize-schema")).isEqualTo(false);
    assertThat(p.getProperty("spring.ai.retry.max-attempts")).isEqualTo(1);
    assertThat(p.getProperty("rag.embedding.batch-size")).isEqualTo(100);
    assertThat(p.getProperty("rag.embedding.retry.max-retries")).isEqualTo(3);
    assertThat(p.getProperty("rag.embedding.retry.initial-backoff")).isEqualTo("1s");
    assertThat(p.getProperty("rag.embedding.retry.max-backoff")).isEqualTo("4s");
    assertThat(p.getProperty("rag.ingest.connector-id")).isEqualTo("http-upload");
    assertThat(p.getProperty("rag.ingest.rate-limit-per-minute")).isEqualTo(10);
    assertThat(p.getProperty("rag.ingest.rate-limit-max-identities")).isEqualTo(10000);
    assertThat(p.getProperty("rag.ingest.max-documents")).isEqualTo(500);
    assertThat(p.getProperty("rag.ingest.transaction-timeout")).isEqualTo("120s");
    assertThat(p.getProperty("rag.retention.quarantined-chunks")).isEqualTo("30d");
    assertThat(p.getProperty("rag.retention.audit-records")).isEqualTo("90d");
    assertThat(p.getProperty("rag.retention.cron")).isEqualTo("0 30 3 * * *");
    assertThat(p.getProperty("rag.retention.batch-size")).isEqualTo(1000);
    assertThat(p.getProperty("rag.mcp.app-base-url")).isEqualTo("http://127.0.0.1:8080");
    assertThat(p.getProperty("rag.mcp.smoke-test-timeout")).isEqualTo("120s");
  }

  @Test
  void apiKeyHasNoFallbackExceptEmpty() throws IOException {
    String raw =
        new String(
            new ClassPathResource("application.yml").getInputStream().readAllBytes(),
            StandardCharsets.UTF_8);
    PropertySource<?> p = yml();
    assertThat(p.getProperty("rag.ingest.api-key")).isEqualTo("${RAG_API_KEY:}");
    assertThat(p.getProperty("rag.mcp.api-key")).isEqualTo("${RAG_API_KEY:}");
    assertThat(raw.split("RAG_API_KEY", -1).length - 1).isEqualTo(2);
  }
}
