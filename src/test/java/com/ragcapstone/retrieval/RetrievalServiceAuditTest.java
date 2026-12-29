package com.ragcapstone.retrieval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragcapstone.config.RetrievalProperties;
import com.ragcapstone.error.ExternalServiceError;
import com.ragcapstone.error.ValidationError;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class RetrievalServiceAuditTest {

  private static final AccessFilter ACCESS =
      new AccessFilter("local", List.of("internal"), List.of("reader"));
  private static final float[] VECTOR = new float[768];

  private final RetrievalProperties props =
      new RetrievalProperties(
          5,
          50,
          0.75,
          512,
          new RetrievalProperties.Access("local", List.of("internal"), List.of("reader")));
  private final QueryGuard guard = mock(QueryGuard.class);
  private final QueryEmbeddingService embedding = mock(QueryEmbeddingService.class);
  private final ChunkSearchRepository search = mock(ChunkSearchRepository.class);
  private final RetrievedChunkCheck check = mock(RetrievedChunkCheck.class);
  private final RetrievalAuditLogger audit = mock(RetrievalAuditLogger.class);
  private final RetrievalService service =
      new RetrievalService(guard, embedding, search, check, audit, props);

  private static RetrievalRequest request(Integer topK) {
    return new RetrievalRequest("a question", ACCESS, topK, null);
  }

  private static RetrievedChunk chunk() {
    return new RetrievedChunk(
        UUID.randomUUID(),
        UUID.randomUUID(),
        "d.pdf",
        0,
        null,
        null,
        0,
        1,
        "t",
        0.9,
        false,
        List.of());
  }

  private void happyPath(List<RetrievedChunk> result) {
    when(guard.check(any())).thenReturn(new GuardedQuery("a question", 3));
    when(embedding.embed(any())).thenReturn(VECTOR);
    when(embedding.modelName()).thenReturn("gemini-embedding-001");
    when(embedding.dimensions()).thenReturn(768);
    when(search.search(any(), any(), anyInt(), anyDouble())).thenReturn(List.of());
    when(check.apply(any(), any())).thenReturn(result);
  }

  private AuditEntry onlyAudit() {
    ArgumentCaptor<AuditEntry> captor = ArgumentCaptor.forClass(AuditEntry.class);
    verify(audit, times(1)).record(captor.capture());
    return captor.getValue();
  }

  @Test
  void everyOutcomeIsAuditedExactlyOnceAndErrorsAreRethrown() {
    happyPath(List.of(chunk()));
    service.retrieve(request(null), "caller-a");
    AuditEntry returned = onlyAudit();
    assertThat(returned.outcome()).isEqualTo(AuditOutcome.RETURNED);
    assertThat(returned.caller()).isEqualTo("caller-a");
    assertThat(returned.topK()).isEqualTo(5);
    assertThat(returned.similarityThreshold()).isEqualTo(0.75);
    assertThat(returned.latencyMs()).isGreaterThanOrEqualTo(0);

    assertOutcome(AuditOutcome.EMPTY, List.of(), null);
    assertOutcome(AuditOutcome.REJECTED_VALIDATION, null, request(0));
    assertFailure(AuditOutcome.REJECTED_TOO_LONG, new QueryTooLongError(512), Stage.GUARD);
    assertFailure(
        AuditOutcome.REJECTED_INJECTION, new QueryRejectedError(List.of("X")), Stage.GUARD);
    assertFailure(
        AuditOutcome.FAILED_EMBEDDING, new EmbeddingNotConfiguredError(), Stage.EMBEDDING);
    assertFailure(AuditOutcome.FAILED_EMBEDDING, new ExternalServiceError("x"), Stage.EMBEDDING);
    assertFailure(AuditOutcome.FAILED_DATABASE, new DatabaseUnavailableError(), Stage.SEARCH);
    assertFailure(AuditOutcome.FAILED_INTERNAL, new IllegalStateException("x"), Stage.SEARCH);
  }

  private enum Stage {
    GUARD,
    EMBEDDING,
    SEARCH
  }

  private void assertOutcome(
      AuditOutcome expected, List<RetrievedChunk> chunks, RetrievalRequest bad) {
    org.mockito.Mockito.reset(audit, guard, embedding, search, check);
    if (bad != null) {
      assertThatThrownBy(() -> service.retrieve(bad)).isInstanceOf(ValidationError.class);
    } else {
      happyPath(chunks);
      service.retrieve(request(null));
    }
    assertThat(onlyAudit().outcome()).isEqualTo(expected);
  }

  private void assertFailure(AuditOutcome expected, RuntimeException failure, Stage stage) {
    org.mockito.Mockito.reset(audit, guard, embedding, search, check);
    happyPath(List.of());
    switch (stage) {
      case GUARD -> when(guard.check(any())).thenThrow(failure);
      case EMBEDDING -> when(embedding.embed(any())).thenThrow(failure);
      case SEARCH -> when(search.search(any(), any(), anyInt(), anyDouble())).thenThrow(failure);
    }
    assertThatThrownBy(() -> service.retrieve(request(null), "c")).isSameAs(failure);
    assertThat(onlyAudit().outcome()).isEqualTo(expected);
  }

  @Test
  void nullAccessFilterIsAValidationErrorBeforeAnyCollaboratorRuns() {
    assertThatThrownBy(() -> service.retrieve(new RetrievalRequest("q", null, null, null)))
        .isInstanceOf(ValidationError.class);
    verifyNoInteractions(guard, search, check);
    verify(embedding, never()).embed(any());
    AuditEntry entry = onlyAudit();
    assertThat(entry.outcome()).isEqualTo(AuditOutcome.REJECTED_VALIDATION);
    assertThat(entry.request().access()).isNull();
  }

  @Test
  void callerDefaultsToServiceAndCanBeNamed() {
    happyPath(List.of());
    service.retrieve(request(null));
    service.retrieve(request(null), "mcp:query_vectors");
    ArgumentCaptor<AuditEntry> captor = ArgumentCaptor.forClass(AuditEntry.class);
    verify(audit, times(2)).record(captor.capture());
    assertThat(captor.getAllValues())
        .extracting(AuditEntry::caller)
        .containsExactly("service", "mcp:query_vectors");
  }

  @Test
  void auditWriteFailureDoesNotChangeTheResult() {
    List<RetrievedChunk> chunks = List.of(chunk());
    happyPath(chunks);
    RetrievalAuditLogger throwingSink =
        new RetrievalAuditLogger(
            new ObjectMapper(),
            Clock.systemUTC(),
            line -> {
              throw new IllegalStateException("sink down");
            },
            error -> {});
    RetrievalService withBadAudit =
        new RetrievalService(guard, embedding, search, check, throwingSink, props);
    assertThat(withBadAudit.retrieve(request(null)).chunks()).isEqualTo(chunks);
    verify(audit, never()).record(any());
  }
}
