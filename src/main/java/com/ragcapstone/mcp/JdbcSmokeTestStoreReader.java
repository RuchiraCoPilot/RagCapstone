package com.ragcapstone.mcp;

import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** {@link SmokeTestStoreReader} over the read-only database role. */
@Component
@Profile("mcp")
public class JdbcSmokeTestStoreReader implements SmokeTestStoreReader {

  private final JdbcTemplate jdbc;

  public JdbcSmokeTestStoreReader(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public int storedChunkCount(UUID documentId) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM document_chunks WHERE document_id = ?", Integer.class, documentId);
  }

  @Override
  public int chunksWith768Dimensions(UUID documentId) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM document_chunks WHERE document_id = ? AND vector_dims(embedding) = 768",
        Integer.class,
        documentId);
  }
}
