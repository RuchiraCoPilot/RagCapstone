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
    long start = System.nanoTime();
    Limits limits = new Limits(request.topK(), request.similarityThreshold());
    try {
      RetrievalResult result = run(request, limits, start);
      AuditOutcome outcome = result.chunks().isEmpty() ? AuditOutcome.EMPTY : AuditOutcome.RETURNED;
      record(caller, request, limits, outcome, result.chunks(), start);
      return result;
    } catch (RuntimeException failure) {
      record(caller, request, limits, outcomeOf(failure), List.of(), start);
      throw failure;
    }
  }

  private RetrievalResult run(RetrievalRequest request, Limits limits, long start) {
    if (request.access() == null) {
      throw new ValidationError("The access filter is required.");
    }
    request.access().requireValid();
    RetrievalLimits resolved = RetrievalLimits.resolve(request, props);
    limits.topK = resolved.topK();
    limits.threshold = resolved.similarityThreshold();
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
        elapsedMs(start));
  }

  private void record(
      String caller,
      RetrievalRequest request,
      Limits limits,
      AuditOutcome outcome,
      List<RetrievedChunk> chunks,
      long start) {
    audit.record(
        new AuditEntry(
            caller,
            request,
            limits.topK,
            limits.threshold,
            embedding.modelName(),
            outcome,
            chunks,
            elapsedMs(start)));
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

  private static long elapsedMs(long startNanos) {
    return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
  }

  /** The limits as far as they are known when the call ends, for the audit entry. */
  private static final class Limits {
    private Integer topK;
    private Double threshold;

    private Limits(Integer topK, Double threshold) {
      this.topK = topK;
      this.threshold = threshold;
    }
  }
}
