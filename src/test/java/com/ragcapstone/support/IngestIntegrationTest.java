package com.ragcapstone.support;

import com.ragcapstone.ingest.ResilientEmbeddingModel;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

/** Whole application, real PostgreSQL, fake embedding model, empty ingest tables for every test. */
@Import(FakeEmbeddingConfig.class)
@TestPropertySource(properties = "rag.ingest.rate-limit-per-minute=100000")
public abstract class IngestIntegrationTest extends AppModeIntegrationTest {

  @Autowired protected JdbcTemplate jdbc;
  @Autowired protected RecordingSleeper sleeper;
  @Autowired private EmbeddingModel embeddingModel;

  protected FakeEmbeddingModel fake;

  @BeforeEach
  void resetIngestState() {
    fake = (FakeEmbeddingModel) ((ResilientEmbeddingModel) embeddingModel).delegate();
    fake.reset();
    sleeper.reset();
    jdbc.execute("TRUNCATE quarantined_chunks");
    jdbc.execute("TRUNCATE ingestion_audit_records, documents CASCADE");
  }
}
