package com.ragcapstone.ingest;

import com.ragcapstone.ingestion.DocumentResult;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Saves every chunk of a held upload for review, in its own transaction. Never throws. */
@Component
@Profile("!mcp")
public class QuarantineWriter {

  private static final Logger LOG = LoggerFactory.getLogger(QuarantineWriter.class);

  private final QuarantinedChunkRepository repository;
  private final TransactionTemplate newTransaction;

  public QuarantineWriter(
      QuarantinedChunkRepository repository, PlatformTransactionManager transactionManager) {
    this.repository = repository;
    this.newTransaction = new TransactionTemplate(transactionManager);
    this.newTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
  }

  /** Holds all chunks of {@code result}; without an audit row (empty) nothing can be saved. */
  public void holdAll(Optional<UUID> auditId, UUID documentIdOrNull, DocumentResult result) {
    if (auditId.isEmpty()) {
      LOG.warn(
          "Held chunks dropped because no audit record exists count={}", result.chunks().size());
      return;
    }
    try {
      List<QuarantinedChunkEntity> entities =
          result.chunks().stream()
              .map(chunk ->
                  QuarantinedChunkEntity.from(
                      auditId.get(), documentIdOrNull, result.screening().flags(), chunk))
              .toList();
      newTransaction.executeWithoutResult(status -> repository.saveAll(entities));
    } catch (RuntimeException e) {
      LOG.error("Held chunks could not be saved exception={}", e.getClass().getSimpleName());
    }
  }
}
