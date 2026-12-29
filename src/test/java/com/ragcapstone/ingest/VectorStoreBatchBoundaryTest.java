package com.ragcapstone.ingest;

import static com.ragcapstone.support.IngestTestData.chunks;
import static com.ragcapstone.support.IngestTestData.result;
import static org.assertj.core.api.Assertions.assertThat;

import com.ragcapstone.ingestion.DocumentChunk;
import com.ragcapstone.support.IngestIntegrationTest;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Runs with the production batch size (100). */
class VectorStoreBatchBoundaryTest extends IngestIntegrationTest {

  @Autowired VectorStoreService service;

  private StoredDocument store(String name, int count) {
    List<DocumentChunk> chunks = chunks(count, name);
    return service.replace(result(name, chunks), chunks, List.of(), null);
  }

  @Test
  void exactly100ChunksNeedOneEmbeddingCall() {
    StoredDocument stored = store("hundred.pdf", 100);
    assertThat(fake.calls()).isEqualTo(1);
    assertThat(stored.chunkCount()).isEqualTo(100);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM document_chunks", Integer.class))
        .isEqualTo(100);
  }

  @Test
  void oneHundredAndOneChunksNeedTwoEmbeddingCalls() {
    StoredDocument stored = store("hundred-one.pdf", 101);
    assertThat(fake.calls()).isEqualTo(2);
    assertThat(fake.batchSizes()).containsExactly(100, 1);
    assertThat(stored.chunkCount()).isEqualTo(101);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM document_chunks", Integer.class))
        .isEqualTo(101);
  }
}
