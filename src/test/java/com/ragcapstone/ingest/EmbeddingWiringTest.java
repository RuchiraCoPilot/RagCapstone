package com.ragcapstone.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragcapstone.support.IngestIntegrationTest;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@TestPropertySource(properties = "rag.embedding.batch-size=2")
class EmbeddingWiringTest extends IngestIntegrationTest {

  @Autowired VectorStore vectorStore;
  @Autowired PlatformTransactionManager tm;
  @Autowired ApplicationContext context;

  @Test
  void pgVectorStoreEmbedsInFixedBatchesThroughTheDecorator() {
    UUID documentId = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO documents (id, name, sha256, media_type, chunk_count,"
            + " quarantined_chunk_count, last_ingested_at) VALUES (?, 'wiring', 'x', 'x', 0, 0, now())",
        documentId);
    List<Document> documents =
        IntStream.range(0, 5)
            .mapToObj(i ->
                new Document(
                    UUID.randomUUID().toString(),
                    "text " + i,
                    java.util.Map.of("documentId", documentId.toString(), "chunkIndex", i)))
            .toList();
    TransactionTemplate tx = new TransactionTemplate(tm);
    tx.executeWithoutResult(status -> {
      vectorStore.add(documents);
      assertThat(fake.calls()).isEqualTo(3);
      assertThat(fake.batchSizes()).containsExactly(2, 2, 1);
      Integer rows =
          jdbc.queryForObject(
              "SELECT count(*) FROM document_chunks WHERE document_id = ?"
                  + " AND vector_dims(embedding) = 768",
              Integer.class,
              documentId);
      assertThat(rows).isEqualTo(5);
      status.setRollbackOnly();
    });
  }

  @Test
  void everyEmbeddingModelBeanIsWrapped() {
    assertThat(context.getBeansOfType(EmbeddingModel.class).values())
        .isNotEmpty()
        .allSatisfy(m -> assertThat(m).isInstanceOf(ResilientEmbeddingModel.class));
  }
}
