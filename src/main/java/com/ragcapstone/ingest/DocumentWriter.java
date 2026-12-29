package com.ragcapstone.ingest;

import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** The document table's writes. Every statement is parameterized (API-14). */
@Component
@Profile("!mcp")
public class DocumentWriter {

  /** The stable ID of the document, and whether this call created it. */
  public record UpsertResult(UUID id, boolean inserted) {}

  private final JdbcClient jdbc;

  public DocumentWriter(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * Creates the document or updates it, and keeps the row locked until the transaction ends, so two
   * uploads of one name run one after the other.
   */
  public UpsertResult upsertAndLock(
      String name, String sha256, String mediaType, Integer pageCount) {
    return jdbc.sql(
            "INSERT INTO documents (name, sha256, media_type, page_count, chunk_count,"
                + " quarantined_chunk_count, last_ingested_at)"
                + " VALUES (:name, :sha256, :mediaType, :pageCount, 0, 0, now())"
                + " ON CONFLICT (name) DO UPDATE SET sha256 = EXCLUDED.sha256,"
                + " media_type = EXCLUDED.media_type, page_count = EXCLUDED.page_count,"
                + " updated_at = now()"
                + " RETURNING id, (xmax = 0) AS inserted")
        .param("name", name)
        .param("sha256", sha256)
        .param("mediaType", mediaType)
        .param("pageCount", pageCount, java.sql.Types.INTEGER)
        .query((rs, row) ->
            new UpsertResult(rs.getObject("id", UUID.class), rs.getBoolean("inserted")))
        .single();
  }

  public void deleteChunks(UUID documentId) {
    jdbc.sql("DELETE FROM document_chunks WHERE document_id = :id")
        .param("id", documentId)
        .update();
  }

  public void updateCounts(UUID documentId, int chunkCount, int quarantinedChunkCount) {
    jdbc.sql(
            "UPDATE documents SET chunk_count = :chunks, quarantined_chunk_count = :held,"
                + " last_ingested_at = now(), updated_at = now() WHERE id = :id")
        .param("chunks", chunkCount)
        .param("held", quarantinedChunkCount)
        .param("id", documentId)
        .update();
  }
}
