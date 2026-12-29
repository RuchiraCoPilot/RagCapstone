package com.ragcapstone.retrieval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragcapstone.web.RequestIdFilter;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

class RetrievalAuditLoggerTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2026-12-29T10:00:00Z"), ZoneOffset.UTC);
  private static final String QUESTION = "zq-question-sentinel";
  private static final AccessFilter ACCESS =
      new AccessFilter("local", List.of("internal"), List.of("reader"));

  private final List<String> lines = new ArrayList<>();
  private final List<String> errors = new ArrayList<>();
  private final RetrievalAuditLogger logger =
      new RetrievalAuditLogger(MAPPER, CLOCK, lines::add, errors::add);

  @AfterEach
  void clearMdc() {
    MDC.clear();
  }

  private static RetrievedChunk chunk(int index, double score, boolean withheld) {
    return new RetrievedChunk(
        UUID.randomUUID(),
        UUID.randomUUID(),
        "zq-document-sentinel.pdf",
        index,
        null,
        null,
        0,
        1,
        withheld ? null : "chunk text sentinel",
        score,
        withheld,
        List.of());
  }

  private static AuditEntry entry(AuditOutcome outcome, List<RetrievedChunk> chunks) {
    return new AuditEntry(
        "service",
        new RetrievalRequest(QUESTION, ACCESS, null, null),
        5,
        0.75,
        "gemini-embedding-001",
        outcome,
        chunks,
        12);
  }

  @Test
  void writesOneJsonLineWithTheDesignFields() throws Exception {
    RetrievedChunk a = chunk(0, 0.9, false);
    RetrievedChunk b = chunk(1, 0.8, true);
    logger.record(entry(AuditOutcome.RETURNED, List.of(a, b)));
    assertThat(lines).hasSize(1);
    JsonNode json = MAPPER.readTree(lines.get(0));
    List<String> names = new ArrayList<>();
    json.fieldNames().forEachRemaining(names::add);
    assertThat(names)
        .containsExactly(
            "timestamp",
            "requestId",
            "caller",
            "queryHash",
            "tenantHash",
            "filters",
            "topK",
            "similarityThreshold",
            "embeddingModel",
            "outcome",
            "results",
            "latencyMs");
    assertThat(json.get("timestamp").asText()).isEqualTo("2026-12-29T10:00:00Z");
    assertThat(json.get("queryHash").asText()).matches("[0-9a-f]{64}");
    assertThat(json.get("tenantHash").asText()).matches("[0-9a-f]{64}");
    assertThat(json.get("filters").get("roles").get(0).asText()).isEqualTo("reader");
    JsonNode results = json.get("results");
    assertThat(results).hasSize(2);
    assertThat(results.get(0).get("chunkId").asText()).isEqualTo(a.chunkId().toString());
    assertThat(results.get(0).get("documentId").asText()).isEqualTo(a.documentId().toString());
    assertThat(results.get(0).get("chunkIndex").asInt()).isEqualTo(0);
    assertThat(results.get(0).get("score").asDouble()).isEqualTo(0.9);
    assertThat(results.get(1).get("withheld").asBoolean()).isTrue();
  }

  @Test
  void neverContainsQuestionChunkTextOrDocumentName() {
    logger.record(entry(AuditOutcome.RETURNED, List.of(chunk(0, 0.9, false))));
    assertThat(lines.get(0))
        .doesNotContain(QUESTION)
        .doesNotContain("chunk text sentinel")
        .doesNotContain("zq-document-sentinel");
  }

  @Test
  void everyOutcomeIsWritten() throws Exception {
    for (AuditOutcome outcome : AuditOutcome.values()) {
      logger.record(entry(outcome, List.of()));
    }
    assertThat(lines).hasSize(AuditOutcome.values().length);
    for (int i = 0; i < lines.size(); i++) {
      assertThat(MAPPER.readTree(lines.get(i)).get("outcome").asText())
          .isEqualTo(AuditOutcome.values()[i].name());
    }
  }

  @Test
  void missingFilterAndQueryAreNull() throws Exception {
    logger.record(
        new AuditEntry(
            "service",
            new RetrievalRequest(null, null, null, null),
            null,
            null,
            "m",
            AuditOutcome.REJECTED_VALIDATION,
            List.of(),
            1));
    assertThat(lines).hasSize(1);
    JsonNode json = MAPPER.readTree(lines.get(0));
    assertThat(json.get("tenantHash").isNull()).isTrue();
    assertThat(json.get("filters").isNull()).isTrue();
    assertThat(json.get("queryHash").isNull()).isTrue();
  }

  @Test
  void requestIdComesFromTheMdcOrIsGenerated() throws Exception {
    MDC.put(RequestIdFilter.MDC_KEY, "req-123");
    logger.record(entry(AuditOutcome.EMPTY, List.of()));
    MDC.clear();
    logger.record(entry(AuditOutcome.EMPTY, List.of()));
    assertThat(MAPPER.readTree(lines.get(0)).get("requestId").asText()).isEqualTo("req-123");
    assertThat(UUID.fromString(MAPPER.readTree(lines.get(1)).get("requestId").asText()))
        .isNotNull();
  }

  @Test
  void auditWriteFailureIsLoggedAndNeverThrown() throws Exception {
    RetrievalAuditLogger failingSink =
        new RetrievalAuditLogger(
            MAPPER,
            CLOCK,
            line -> {
              throw new IllegalStateException("secret " + QUESTION);
            },
            errors::add);
    ObjectMapper broken = mock(ObjectMapper.class);
    when(broken.writeValueAsString(any()))
        .thenThrow(new IllegalArgumentException("secret " + QUESTION));
    RetrievalAuditLogger failingMapper =
        new RetrievalAuditLogger(broken, CLOCK, lines::add, errors::add);
    assertThatCode(() -> failingSink.record(entry(AuditOutcome.RETURNED, List.of())))
        .doesNotThrowAnyException();
    assertThatCode(() -> failingMapper.record(entry(AuditOutcome.RETURNED, List.of())))
        .doesNotThrowAnyException();
    assertThat(errors).hasSize(2);
    assertThat(errors.get(0)).contains("IllegalStateException").doesNotContain(QUESTION);
    assertThat(errors.get(1)).contains("IllegalArgumentException").doesNotContain(QUESTION);
    assertThat(lines).isEmpty();
  }
}
