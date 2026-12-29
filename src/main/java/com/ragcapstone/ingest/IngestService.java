package com.ragcapstone.ingest;

import com.ragcapstone.config.IngestProperties;
import com.ragcapstone.error.AppError;
import com.ragcapstone.error.DocumentQuarantinedError;
import com.ragcapstone.error.ErrorResponse.FieldIssue;
import com.ragcapstone.error.ExternalServiceError;
import com.ragcapstone.error.PayloadTooLargeError;
import com.ragcapstone.error.QuotaExceededError;
import com.ragcapstone.error.UnprocessableDocumentError;
import com.ragcapstone.error.UnsupportedFileTypeError;
import com.ragcapstone.ingest.IngestionAuditService.AuditOutcome;
import com.ragcapstone.ingestion.DocumentChunk;
import com.ragcapstone.ingestion.DocumentProcessingService;
import com.ragcapstone.ingestion.DocumentResult;
import com.ragcapstone.ingestion.DocumentSource;
import com.ragcapstone.ingestion.DocumentStatus;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

/**
 * Runs one upload: process, apply the quarantine policy, check the quota, store. The audit row is
 * finished on every path. No web types.
 */
@Service
@Profile("!mcp")
public class IngestService {

  private static final Logger LOG = LoggerFactory.getLogger(IngestService.class);

  private final DocumentProcessingService processing;
  private final QuarantinePolicy policy;
  private final VectorStoreService store;
  private final QuarantineWriter writer;
  private final IngestionAuditService audit;
  private final DocumentRepository documents;
  private final IngestProperties props;
  private final Clock clock;

  public IngestService(
      DocumentProcessingService processing,
      QuarantinePolicy policy,
      VectorStoreService store,
      QuarantineWriter writer,
      IngestionAuditService audit,
      DocumentRepository documents,
      IngestProperties props,
      Clock clock) {
    this.processing = processing;
    this.policy = policy;
    this.store = store;
    this.writer = writer;
    this.audit = audit;
    this.documents = documents;
    this.props = props;
    this.clock = clock;
  }

  /** One upload in flight: its audit row (if one could be written) and its start time. */
  private record Upload(Optional<UUID> auditId, Instant started, DocumentResult result) {}

  public IngestResult ingest(DocumentSource source, String requestId) {
    Instant started = clock.instant();
    Optional<UUID> auditId = audit.begin(requestId);
    DocumentResult result = null;
    try {
      result = processing.process(List.of(source)).documents().get(0);
      Upload upload = new Upload(auditId, started, result);
      if (result.status() != DocumentStatus.CHUNKED) {
        throw reject(upload);
      }
      return switch (policy.decide(result)) {
        case QuarantineDecision.Hold hold -> throw hold(upload, hold);
        case QuarantineDecision.Store plan -> storeUpload(upload, plan);
      };
    } catch (AppError e) {
      throw e;
    } catch (RuntimeException e) {
      finish(
          new Upload(auditId, started, result),
          IngestionDecision.FAILED,
          "INTERNAL_ERROR",
          null,
          0,
          0);
      throw e;
    }
  }

  private AppError reject(Upload upload) {
    DocumentResult result = upload.result();
    String message = result.message();
    AppError error =
        switch (result.status()) {
          case UNSUPPORTED_TYPE -> new UnsupportedFileTypeError("UNSUPPORTED_FILE_TYPE", message);
          case TOO_LARGE -> new PayloadTooLargeError("DOCUMENT_TOO_LARGE", message);
          case EMPTY -> new UnprocessableDocumentError("EMPTY_DOCUMENT", message, List.of());
          default -> new UnprocessableDocumentError("UNREADABLE_DOCUMENT", message, List.of());
        };
    finish(upload, IngestionDecision.REJECTED, error.code(), null, 0, 0);
    return error;
  }

  private AppError hold(Upload upload, QuarantineDecision.Hold hold) {
    DocumentResult result = upload.result();
    UUID existing = documents.findIdByName(result.documentName()).orElse(null);
    writer.holdAll(upload.auditId(), existing, result);
    finish(
        upload,
        IngestionDecision.QUARANTINED,
        "DOCUMENT_QUARANTINED",
        existing,
        0,
        result.chunks().size());
    return new DocumentQuarantinedError(
        hold.flags().stream().map(flag -> new FieldIssue("file", flag)).toList());
  }

  private IngestResult storeUpload(Upload upload, QuarantineDecision.Store plan) {
    DocumentResult result = upload.result();
    if (!documents.existsByName(result.documentName())
        && documents.count() >= props.maxDocuments()) {
      finish(upload, IngestionDecision.REJECTED, "STORAGE_QUOTA_EXCEEDED", null, 0, 0);
      throw new QuotaExceededError(
          "The library is full (%d documents). Replace an existing document instead."
              .formatted(props.maxDocuments()));
    }
    StoredDocument stored = replace(upload, plan);
    IngestionDecision decision =
        stored.quarantinedChunkCount() > 0
            ? IngestionDecision.PARTIALLY_QUARANTINED
            : IngestionDecision.STORED;
    long latency =
        finish(
            upload,
            decision,
            null,
            stored.documentId(),
            stored.chunkCount(),
            stored.quarantinedChunkCount());
    LOG.info(
        "Ingested document id={} chunks={} quarantined={} replaced={} latencyMs={}",
        stored.documentId(),
        stored.chunkCount(),
        stored.quarantinedChunkCount(),
        stored.replaced(),
        latency);
    return new IngestResult(
        stored.documentId(),
        result.documentName(),
        stored.chunkCount(),
        stored.quarantinedChunkCount(),
        stored.replaced(),
        latency);
  }

  private StoredDocument replace(Upload upload, QuarantineDecision.Store plan) {
    List<DocumentChunk> flagged = plan.flagged();
    try {
      return store.replace(upload.result(), plan.clean(), flagged, upload.auditId().orElse(null));
    } catch (EmbeddingFailedException e) {
      finish(upload, IngestionDecision.FAILED, "EMBEDDING_SERVICE_ERROR", null, 0, 0);
      LOG.error("Embedding failed attempts={} cause={}", e.attempts(), e.causeClass());
      throw new ExternalServiceError("The embedding service is unavailable. Try again later.");
    }
  }

  /** Finishes the audit row and returns the elapsed milliseconds. */
  private long finish(
      Upload upload,
      IngestionDecision decision,
      String reason,
      UUID documentId,
      int stored,
      int quarantined) {
    long latency = Duration.between(upload.started(), clock.instant()).toMillis();
    audit.finish(
        upload.auditId(),
        new AuditOutcome(
            decision, reason, documentId, upload.result(), stored, quarantined, latency));
    return latency;
  }
}
