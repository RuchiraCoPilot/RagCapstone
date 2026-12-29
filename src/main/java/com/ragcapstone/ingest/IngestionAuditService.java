package com.ragcapstone.ingest;

import com.ragcapstone.config.IngestProperties;
import com.ragcapstone.ingestion.ChunkFlag;
import com.ragcapstone.ingestion.DocumentChunk;
import com.ragcapstone.ingestion.DocumentFlag;
import com.ragcapstone.ingestion.DocumentResult;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Writes one audit row per upload, each step in its own transaction, so the row survives when the
 * upload's own transaction rolls back. Never throws: an audit failure is logged (class name only)
 * and the upload's outcome stays as it was.
 */
@Service
@Profile("!mcp")
public class IngestionAuditService {

  private static final Logger LOG = LoggerFactory.getLogger(IngestionAuditService.class);
  private static final Logger SECURITY = LoggerFactory.getLogger("ragcapstone.security");

  /** What happened to one upload. {@code result} may be null when nothing was read. */
  public record AuditOutcome(
      IngestionDecision decision,
      String reason,
      UUID documentId,
      DocumentResult result,
      int storedChunkCount,
      int quarantinedChunkCount,
      long latencyMs) {}

  /** The columns of the finished row, worked out from an {@link AuditOutcome}. */
  record AuditFacts(
      IngestionDecision decision,
      String reason,
      UUID documentId,
      String sha256,
      String mediaType,
      List<String> documentFlags,
      Map<String, Integer> chunkFlagCounts,
      Map<String, Integer> redactionCounts,
      String signatureVersion,
      int storedChunkCount,
      int quarantinedChunkCount,
      long latencyMs) {}

  private final IngestionAuditRecordRepository repository;
  private final IngestProperties props;
  private final TransactionTemplate newTransaction;

  public IngestionAuditService(
      IngestionAuditRecordRepository repository,
      IngestProperties props,
      PlatformTransactionManager transactionManager) {
    this.repository = repository;
    this.props = props;
    this.newTransaction = new TransactionTemplate(transactionManager);
    this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
  }

  /** Inserts the row as FAILED / IN_PROGRESS, so a crash leaves an honest record. */
  public Optional<UUID> begin(String requestId) {
    return inNewTransaction(() ->
        repository.save(IngestionAuditRecordEntity.begun(requestId, props.connectorId())).id());
  }

  /** Updates the row to the real decision and logs the screening decision (PI-40). */
  public void finish(Optional<UUID> auditId, AuditOutcome outcome) {
    AuditFacts facts = factsOf(outcome);
    SECURITY.info(
        "Ingestion decision documentId={} sha256={} decision={} documentFlags={} chunkFlags={}"
            + " signatureVersion={}",
        facts.documentId(),
        facts.sha256(),
        facts.decision(),
        facts.documentFlags(),
        facts.chunkFlagCounts(),
        facts.signatureVersion());
    auditId.ifPresent(id ->
        inNewTransaction(() -> {
          repository.findById(id).orElseThrow().finish(facts);
          return id;
        }));
  }

  private <T> Optional<T> inNewTransaction(Supplier<T> work) {
    try {
      return Optional.ofNullable(newTransaction.execute(status -> work.get()));
    } catch (RuntimeException e) {
      LOG.error("Audit record could not be written exception={}", e.getClass().getSimpleName());
      return Optional.empty();
    }
  }

  private static AuditFacts factsOf(AuditOutcome outcome) {
    DocumentResult result = outcome.result();
    if (result == null) {
      return new AuditFacts(
          outcome.decision(),
          outcome.reason(),
          outcome.documentId(),
          null,
          null,
          List.of(),
          Map.of(),
          Map.of(),
          null,
          outcome.storedChunkCount(),
          outcome.quarantinedChunkCount(),
          outcome.latencyMs());
    }
    boolean screened = result.screening() != null;
    return new AuditFacts(
        outcome.decision(),
        outcome.reason(),
        outcome.documentId(),
        result.sha256(),
        result.mediaType(),
        screened ? result.screening().flags().stream().map(DocumentFlag::name).toList() : List.of(),
        chunkFlagCounts(result.chunks()),
        result.redactions() == null ? Map.of() : result.redactions().countsByType(),
        screened ? result.screening().signatureVersion() : null,
        outcome.storedChunkCount(),
        outcome.quarantinedChunkCount(),
        outcome.latencyMs());
  }

  private static Map<String, Integer> chunkFlagCounts(List<DocumentChunk> chunks) {
    Map<ChunkFlag, Integer> counts = new EnumMap<>(ChunkFlag.class);
    chunks.forEach(chunk -> chunk.flags().forEach(flag -> counts.merge(flag, 1, Integer::sum)));
    return counts.entrySet().stream()
        .collect(Collectors.toMap(e -> e.getKey().name(), Map.Entry::getValue));
  }
}
