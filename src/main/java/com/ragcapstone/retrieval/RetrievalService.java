package com.ragcapstone.retrieval;

import com.ragcapstone.config.RetrievalProperties;
import com.ragcapstone.error.ExternalServiceError;
import com.ragcapstone.error.ValidationError;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Service;

/**
 * Finds the stored chunks closest in meaning to a question. No web types: TKT-5 and the MCP tool
 * both call this. Every call writes exactly one audit entry, success or failure.
 */
@Service
public class RetrievalService {

  private static final String DEFAULT_CALLER = "service";

  private final QueryGuard guard;
  private final QueryEmbeddingService embedding;
  private final ChunkSearchRepository search;
  private final RetrievedChunkCheck check;
  private final RetrievalAuditLogger audit;
  private final RetrievalProperties props;

  public RetrievalService(
      QueryGuard guard,
      QueryEmbeddingService embedding,
      ChunkSearchRepository search,
      RetrievedChunkCheck check,
      RetrievalAuditLogger audit,
      RetrievalProperties props) {
    this.guard = guard;
    this.embedding = embedding;
    this.search = search;
    this.check = check;
    this.audit = audit;
    this.props = props;
  }

  public RetrievalResult retrieve(RetrievalRequest request) {
    return retrieve(request, DEFAULT_CALLER);
  }

  public RetrievalResult retrieve(RetrievalRequest request, String caller) {
    Call call = new Call(request, caller);
    try {
      RetrievalResult result = run(call);
      AuditOutcome outcome = result.chunks().isEmpty() ? AuditOutcome.EMPTY : AuditOutcome.RETURNED;
      record(call, outcome, result.chunks());
      return result;
    } catch (RuntimeException failure) {
      record(call, outcomeOf(failure), List.of());
      throw failure;
    }
  }

  private RetrievalResult run(Call call) {
    RetrievalRequest request = call.request;
    if (request.access() == null) {
      throw new ValidationError("The access filter is required.");
    }
    request.access().requireValid();
    RetrievalLimits resolved = RetrievalLimits.resolve(request, props);
    call.topK = resolved.topK();
    call.threshold = resolved.similarityThreshold();
    GuardedQuery guarded = guard.check(request.query());
    float[] vector = embedding.embed(guarded.redactedText());
    List<ChunkHit> hits =
        search.search(vector, request.access(), resolved.topK(), resolved.similarityThreshold());
    List<RetrievedChunk> chunks = check.apply(hits, request.access());
    return new RetrievalResult(
        chunks,
        guarded.tokenCount(),
        resolved.topK(),
        resolved.similarityThreshold(),
        embedding.modelName(),
        embedding.dimensions(),
        call.elapsedMs());
  }

  private void record(Call call, AuditOutcome outcome, List<RetrievedChunk> chunks) {
    audit.record(
        new AuditEntry(
            call.caller,
            call.request,
            call.topK,
            call.threshold,
            embedding.modelName(),
            outcome,
            chunks,
            call.elapsedMs()));
  }

  private static AuditOutcome outcomeOf(RuntimeException failure) {
    return switch (failure) {
      case ValidationError e -> AuditOutcome.REJECTED_VALIDATION;
      case QueryTooLongError e -> AuditOutcome.REJECTED_TOO_LONG;
      case QueryRejectedError e -> AuditOutcome.REJECTED_INJECTION;
      case EmbeddingNotConfiguredError e -> AuditOutcome.FAILED_EMBEDDING;
      case ExternalServiceError e -> AuditOutcome.FAILED_EMBEDDING;
      case DatabaseUnavailableError e -> AuditOutcome.FAILED_DATABASE;
      default -> AuditOutcome.FAILED_INTERNAL;
    };
  }

  /** One call's request, caller, clock and the limits as far as they are known, for the audit. */
  private static final class Call {
    private final RetrievalRequest request;
    private final String caller;
    private final long startNanos = System.nanoTime();
    private Integer topK;
    private Double threshold;

    private Call(RetrievalRequest request, String caller) {
      this.request = request;
      this.caller = caller;
      this.topK = request.topK();
      this.threshold = request.similarityThreshold();
    }

    private long elapsedMs() {
      return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
    }
  }
}
