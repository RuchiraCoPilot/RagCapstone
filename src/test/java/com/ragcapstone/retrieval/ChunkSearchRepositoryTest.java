package com.ragcapstone.retrieval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.core.JsonParseException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragcapstone.support.PgvectorTestDatabase;
import com.ragcapstone.support.RetrievalIntegrationTest;
import com.ragcapstone.support.RetrievalTestData;
import com.ragcapstone.support.RetrievalTestData.ChunkSpec;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;

class ChunkSearchRepositoryTest extends RetrievalIntegrationTest {

  private static final AccessFilter ACCESS =
      new AccessFilter("local", List.of("internal"), List.of("reader"));
  private static final double[] SCORES = {0.95, 0.92, 0.91, 0.88, 0.85, 0.80, 0.7499, 0.50};

  @Autowired ChunkSearchRepository repository;
  @Autowired ObjectMapper mapper;
  @Autowired JdbcClient searchJdbc;
  @Autowired PlatformTransactionManager transactionManager;

  private List<ChunkHit> search(int topK, double threshold) {
    return repository.search(RetrievalTestData.queryVector(), ACCESS, topK, threshold);
  }

  private void insertScores() {
    UUID doc = data.document("scores.pdf");
    for (int i = 0; i < SCORES.length; i++) {
      data.chunk(doc, i, "text " + i, SCORES[i]);
    }
  }

  @Test
  void returnsTheNearestChunksAboveTheThresholdBestFirst() {
    insertScores();
    List<ChunkHit> hits = search(50, 0.75);
    assertThat(hits).hasSize(6);
    for (int i = 0; i < 6; i++) {
      assertThat(hits.get(i).score())
          .isCloseTo(SCORES[i], org.assertj.core.data.Offset.offset(1e-5));
    }
  }

  @Test
  void topKLimitsTheRows() {
    insertScores();
    assertThat(search(3, 0.75)).extracting(ChunkHit::chunkIndex).containsExactly(0, 1, 2);
  }

  @Test
  void ordersTiesByDocumentNameThenChunkIndex() {
    UUID b = data.document("b.pdf");
    UUID a = data.document("a.pdf");
    data.chunk(b, 0, "b0", 0.9);
    data.chunk(a, 1, "a1", 0.9);
    data.chunk(a, 0, "a0", 0.9);
    assertThat(search(5, 0.75))
        .extracting(h -> h.documentName() + "/" + h.chunkIndex())
        .containsExactly("a.pdf/0", "a.pdf/1", "b.pdf/0");
  }

  @Test
  void joinsTheDocumentNameAndCarriesMetadata() {
    UUID doc = data.document("meta.pdf");
    data.chunk(
        doc,
        new ChunkSpec(3, "paged text", 0.9, "local", "internal", List.of("reader", "admin"), 2, 3));
    data.chunk(doc, 4, "plain text", 0.8);
    List<ChunkHit> hits = search(5, 0.75);
    ChunkHit paged = hits.get(0);
    assertThat(paged.documentId()).isEqualTo(doc);
    assertThat(paged.documentName()).isEqualTo("meta.pdf");
    assertThat(paged.text()).isEqualTo("paged text");
    assertThat(paged.chunkIndex()).isEqualTo(3);
    assertThat(paged.startOffset()).isEqualTo(300);
    assertThat(paged.endOffset()).isEqualTo(399);
    assertThat(paged.pageNumber()).isEqualTo(2);
    assertThat(paged.lastPageNumber()).isEqualTo(3);
    assertThat(paged.tenantId()).isEqualTo("local");
    assertThat(paged.sensitivityLabel()).isEqualTo("internal");
    assertThat(paged.allowedRoles()).containsExactly("reader", "admin");
    assertThat(hits.get(1).pageNumber()).isNull();
    assertThat(hits.get(1).lastPageNumber()).isNull();
  }

  @Test
  void accessFilterIsAppliedInTheQuery() {
    UUID doc = data.document("access.pdf");
    data.chunk(
        doc,
        new ChunkSpec(0, "other tenant", 0.99, "other", "internal", List.of("reader"), null, null));
    data.chunk(
        doc,
        new ChunkSpec(1, "restricted", 0.99, "local", "restricted", List.of("reader"), null, null));
    data.chunk(
        doc,
        new ChunkSpec(2, "admin only", 0.99, "local", "internal", List.of("admin"), null, null));
    data.chunk(
        doc,
        new ChunkSpec(
            3, "both roles", 0.80, "local", "internal", List.of("reader", "admin"), null, null));
    assertThat(search(5, 0.75)).extracting(ChunkHit::chunkIndex).containsExactly(3);
  }

  @Test
  void filteredSearchStillFillsTopK() throws Exception {
    UUID doc = data.document("many.pdf");
    for (int i = 0; i < 60; i++) {
      data.chunk(
          doc,
          new ChunkSpec(i, "other " + i, 0.99, "other", "internal", List.of("reader"), null, null));
    }
    for (int i = 0; i < 8; i++) {
      data.chunk(doc, 100 + i, "local " + i, 0.90 - i * 0.01);
    }
    DriverManagerDataSource ds =
        new DriverManagerDataSource(
            PgvectorTestDatabase.shared().jdbcUrl("rag") + "?options=-c%20enable_seqscan%3Doff",
            PgvectorTestDatabase.APP_USER,
            PgvectorTestDatabase.APP_PASSWORD);
    ChunkSearchRepository index =
        new ChunkSearchRepository(
            JdbcClient.create(ds), new DataSourceTransactionManager(ds), mapper);
    assertThat(index.search(RetrievalTestData.queryVector(), ACCESS, 5, 0.75)).hasSize(5);
  }

  @Test
  void malformedRowsAreSkippedWithoutError() {
    UUID doc = data.document("bad.pdf");
    data.chunk(doc, 0, "good one", 0.90);
    data.chunk(doc, 1, "good two", 0.85);
    data.rawChunk(doc, "{\"documentId\":\"" + doc + "\"}", 0.99);
    data.rawChunk(doc, "{\"documentId\":\"" + doc + "\",\"tenantId\":\"local\"}", 0.99);
    data.rawChunk(
        doc,
        "{\"documentId\":\""
            + doc
            + "\",\"chunkIndex\":\"abc\",\"tenantId\":\"local\","
            + "\"sensitivityLabel\":\"internal\",\"allowedRoles\":[\"reader\"]}",
        0.99);
    data.rawChunk(
        doc,
        "{\"documentId\":\""
            + doc
            + "\",\"chunkIndex\":7,\"tenantId\":\"local\","
            + "\"sensitivityLabel\":\"internal\",\"allowedRoles\":\"reader\"}",
        0.99);
    List<ChunkHit> hits = search(10, 0.75);
    assertThat(hits).extracting(ChunkHit::chunkIndex).contains(0, 1);
    assertThat(hits).allSatisfy(h -> assertThat(h.chunkIndex()).isIn(0, 1, 7));
    hits.stream()
        .filter(h -> h.chunkIndex() == 7)
        .forEach(h -> assertThat(h.allowedRoles()).isEmpty());
  }

  @Test
  void chunksOfARemovedDocumentAreNotReturned() {
    UUID gone = data.document("gone.pdf");
    UUID kept = data.document("kept.pdf");
    data.chunk(gone, 0, "gone", 0.9);
    data.chunk(kept, 0, "kept", 0.8);
    jdbc.update("DELETE FROM documents WHERE id = ?", gone);
    assertThat(search(5, 0.75)).extracting(ChunkHit::documentName).containsExactly("kept.pdf");
  }

  @Test
  void unreachableDatabaseIsDatabaseUnavailable() {
    int closedPort;
    try (java.net.ServerSocket socket = new java.net.ServerSocket(0)) {
      closedPort = socket.getLocalPort();
    } catch (java.io.IOException e) {
      throw new java.io.UncheckedIOException(e);
    }
    String url = "jdbc:postgresql://localhost:" + closedPort + "/rag?connectTimeout=3";
    DriverManagerDataSource ds =
        new DriverManagerDataSource(
            url, PgvectorTestDatabase.APP_USER, PgvectorTestDatabase.APP_PASSWORD);
    ChunkSearchRepository broken =
        new ChunkSearchRepository(
            JdbcClient.create(ds), new DataSourceTransactionManager(ds), mapper);
    assertThatThrownBy(() -> broken.search(RetrievalTestData.queryVector(), ACCESS, 5, 0.75))
        .isInstanceOf(DatabaseUnavailableError.class);
  }

  @Test
  void searchWorksAsTheReadonlyRoleInAReadOnlyTransaction() {
    UUID doc = data.document("ro.pdf");
    data.chunk(doc, 0, "ro text", 0.9);
    DriverManagerDataSource ds =
        new DriverManagerDataSource(
            PgvectorTestDatabase.shared().jdbcUrl("rag"),
            PgvectorTestDatabase.READONLY_USER,
            PgvectorTestDatabase.READONLY_PASSWORD);
    List<TransactionDefinition> seen = new ArrayList<>();
    PlatformTransactionManager delegate = new DataSourceTransactionManager(ds);
    PlatformTransactionManager recording =
        new PlatformTransactionManager() {
          @Override
          public TransactionStatus getTransaction(TransactionDefinition definition) {
            seen.add(definition);
            return delegate.getTransaction(definition);
          }

          @Override
          public void commit(TransactionStatus status) {
            delegate.commit(status);
          }

          @Override
          public void rollback(TransactionStatus status) {
            delegate.rollback(status);
          }
        };
    ChunkSearchRepository readonly =
        new ChunkSearchRepository(JdbcClient.create(ds), recording, mapper);
    assertThat(readonly.search(RetrievalTestData.queryVector(), ACCESS, 5, 0.75)).hasSize(1);
    assertThat(seen).hasSize(1);
    assertThat(seen.get(0).isReadOnly()).isTrue();
  }

  @Test
  void unreadableMetadataIsSkippedAndLoggedWithTheChunkIdOnly() {
    UUID doc = data.document("unreadable.pdf");
    UUID chunkId = data.chunk(doc, 0, "text that must not be logged", 0.9);
    ObjectMapper failing =
        new ObjectMapper() {
          @Override
          public JsonNode readTree(String content) throws JsonProcessingException {
            throw new JsonParseException(null, "secret-parse-detail");
          }
        };
    ChunkSearchRepository repo = new ChunkSearchRepository(searchJdbc, transactionManager, failing);
    Logger logger = (Logger) LoggerFactory.getLogger(ChunkSearchRepository.class);
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    logger.addAppender(appender);
    try {
      List<ChunkHit> hits = repo.search(RetrievalTestData.queryVector(), ACCESS, 5, 0.75);
      assertThat(hits).isEmpty();
    } finally {
      logger.detachAppender(appender);
    }
    assertThat(appender.list).hasSize(1);
    ILoggingEvent event = appender.list.get(0);
    assertThat(event.getLevel().toString()).isEqualTo("WARN");
    assertThat(event.getFormattedMessage())
        .contains(chunkId.toString())
        .contains("JsonParseException")
        .doesNotContain("secret-parse-detail")
        .doesNotContain("text that must not be logged");
  }
}
