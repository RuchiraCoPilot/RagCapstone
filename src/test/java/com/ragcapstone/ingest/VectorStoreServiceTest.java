package com.ragcapstone.ingest;

import static com.ragcapstone.support.IngestTestData.chunk;
import static com.ragcapstone.support.IngestTestData.chunks;
import static com.ragcapstone.support.IngestTestData.result;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doThrow;

import com.ragcapstone.ingestion.ChunkFlag;
import com.ragcapstone.ingestion.DocumentChunk;
import com.ragcapstone.ingestion.DocumentResult;
import com.ragcapstone.support.IngestIntegrationTest;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.TransactionException;

@TestPropertySource(
    properties = {"rag.embedding.batch-size=2", "rag.ingest.transaction-timeout=1s"})
class VectorStoreServiceTest extends IngestIntegrationTest {

  @Autowired VectorStoreService service;
  @MockitoSpyBean DocumentWriter writer;

  private StoredDocument store(String name, List<DocumentChunk> chunks) {
    DocumentResult result = result(name, chunks);
    return service.replace(result, chunks, List.of(), null);
  }

  private List<Map<String, Object>> rows(UUID documentId) {
    return jdbc.queryForList(
        "SELECT content, metadata::text AS metadata, vector_dims(embedding) AS dims"
            + " FROM document_chunks WHERE document_id = ?::uuid ORDER BY content",
        documentId.toString());
  }

  @Test
  void storesChunksWithMetadataAndEmbeddings() {
    StoredDocument stored = store("one.pdf", chunks(3, "alpha"));
    assertThat(stored.replaced()).isFalse();
    assertThat(stored.chunkCount()).isEqualTo(3);
    List<Map<String, Object>> rows = rows(stored.documentId());
    assertThat(rows).hasSize(3);
    assertThat(rows).allSatisfy(row -> assertThat(row.get("dims")).isEqualTo(768));
    String metadata = (String) rows.get(0).get("metadata");
    assertThat(metadata)
        .contains("\"documentId\"")
        .contains(stored.documentId().toString())
        .contains("\"chunkIndex\"", "\"startOffset\"", "\"endOffset\"", "\"tokenCount\"")
        .contains("\"tenantId\"", "\"sensitivityLabel\"", "\"allowedRoles\"")
        .doesNotContain("pageNumber");
    assertThat(
            jdbc.queryForObject(
                "SELECT chunk_count FROM documents WHERE id = ?",
                Integer.class,
                stored.documentId()))
        .isEqualTo(3);
  }

  @Test
  void embedsInBatchesOfTheConfiguredSize() {
    store("batches.pdf", chunks(5, "beta"));
    assertThat(fake.calls()).isEqualTo(3);
  }

  @Test
  void reuploadReplacesChunksAndKeepsTheId() {
    StoredDocument first = store("same.pdf", chunks(3, "old"));
    StoredDocument second = store("same.pdf", chunks(2, "new"));
    assertThat(second.replaced()).isTrue();
    assertThat(second.documentId()).isEqualTo(first.documentId());
    List<Map<String, Object>> rows = rows(second.documentId());
    assertThat(rows).hasSize(2);
    assertThat(rows).allSatisfy(row -> assertThat((String) row.get("content")).startsWith("new"));
    assertThat(
            jdbc.queryForObject(
                "SELECT count(DISTINCT metadata->>'chunkIndex') FROM document_chunks WHERE document_id = ?",
                Integer.class,
                second.documentId()))
        .isEqualTo(2);
  }

  @Test
  void concurrentUploadsOfOneNameEndConsistent() throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      Future<StoredDocument> a = pool.submit(() -> store("race.pdf", chunks(6, "six")));
      Future<StoredDocument> b = pool.submit(() -> store("race.pdf", chunks(4, "four")));
      a.get(60, TimeUnit.SECONDS);
      b.get(60, TimeUnit.SECONDS);
    } finally {
      pool.shutdownNow();
    }
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM documents WHERE name = 'race.pdf'", Integer.class))
        .isEqualTo(1);
    Integer rows = jdbc.queryForObject("SELECT count(*) FROM document_chunks", Integer.class);
    Integer counted =
        jdbc.queryForObject(
            "SELECT chunk_count FROM documents WHERE name = 'race.pdf'", Integer.class);
    assertThat(rows).isIn(6, 4).isEqualTo(counted);
  }

  @Test
  void embeddingFailureOnTheSecondBatchKeepsOldChunks() {
    StoredDocument first = store("keep.pdf", chunks(3, "old"));
    fake.reset();
    fake.failOnCall(2, () -> new IllegalStateException("boom"));
    assertThatThrownBy(() -> store("keep.pdf", chunks(5, "new")))
        .isInstanceOf(EmbeddingFailedException.class);
    List<Map<String, Object>> rows = rows(first.documentId());
    assertThat(rows).hasSize(3);
    assertThat(rows).allSatisfy(row -> assertThat((String) row.get("content")).startsWith("old"));
    assertThat(
            jdbc.queryForObject(
                "SELECT chunk_count FROM documents WHERE id = ?",
                Integer.class,
                first.documentId()))
        .isEqualTo(3);
  }

  @Test
  void databaseFailureAfterTheDeleteKeepsOldChunks() {
    StoredDocument first = store("dbfail.pdf", chunks(3, "old"));
    doThrow(new IllegalStateException("db down"))
        .when(writer)
        .updateCounts(any(), anyInt(), anyInt());
    assertThatThrownBy(() -> store("dbfail.pdf", chunks(2, "new")))
        .isInstanceOf(IllegalStateException.class);
    List<Map<String, Object>> rows = rows(first.documentId());
    assertThat(rows).hasSize(3);
    assertThat(rows).allSatisfy(row -> assertThat((String) row.get("content")).startsWith("old"));
  }

  @Test
  void flaggedChunksAreSavedWithoutEmbeddingsOrDropped() {
    UUID audit = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO ingestion_audit_records (id, request_id, connector_id, decision) VALUES (?, 'r', 'c', 'FAILED')",
        audit);
    List<DocumentChunk> clean = List.of(chunk(0, "clean text", List.of()));
    List<DocumentChunk> flagged =
        List.of(chunk(1, "flagged text", List.of(ChunkFlag.INJECTION_PATTERN)));
    DocumentResult result = result("flags.pdf", List.of(clean.get(0), flagged.get(0)));
    StoredDocument stored = service.replace(result, clean, flagged, audit);
    assertThat(stored.quarantinedChunkCount()).isEqualTo(1);
    assertThat(rows(stored.documentId())).hasSize(1);
    Map<String, Object> held =
        jdbc.queryForMap(
            "SELECT content, chunk_flags::text AS flags, tenant_id FROM quarantined_chunks");
    assertThat(held.get("content")).isEqualTo("flagged text");
    assertThat((String) held.get("flags")).contains("INJECTION_PATTERN");
    assertThat(held.get("tenant_id")).isEqualTo("local");

    jdbc.execute("TRUNCATE quarantined_chunks");
    StoredDocument dropped = service.replace(result, clean, flagged, null);
    assertThat(dropped.quarantinedChunkCount()).isZero();
    assertThat(jdbc.queryForObject("SELECT count(*) FROM quarantined_chunks", Integer.class))
        .isZero();
  }

  @Test
  void timeoutIsAppliedToTheTransaction() {
    StoredDocument first = store("slow.pdf", chunks(3, "old"));
    fake.reset();
    CountDownLatch never = new CountDownLatch(1);
    fake.afterEachCall(() -> {
      try {
        never.await(2500, TimeUnit.MILLISECONDS);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
    });
    assertThatThrownBy(() -> store("slow.pdf", chunks(2, "new")))
        .isInstanceOf(TransactionException.class);
    fake.reset();
    List<Map<String, Object>> rows = rows(first.documentId());
    assertThat(rows).hasSize(3);
    assertThat(rows).allSatisfy(row -> assertThat((String) row.get("content")).startsWith("old"));
  }
}
