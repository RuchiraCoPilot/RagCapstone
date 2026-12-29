package com.ragcapstone.retrieval;

import com.ragcapstone.ingestion.redaction.RedactionResult;
import com.ragcapstone.ingestion.redaction.SensitiveDataRedactor;
import com.ragcapstone.ingestion.screening.InjectionScanner;
import com.ragcapstone.ingestion.screening.SignatureMatch;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * The last look at what the database returned: re-checks the access tags (RAG-15), withholds text
 * that matches an injection signature (RAG-16, PI-10) and masks personal data and secrets
 * (DATA-11/12). Order, rank and score are kept.
 */
@Component
public class RetrievedChunkCheck {

  private static final Logger SECURITY = LoggerFactory.getLogger("ragcapstone.security");

  private final InjectionScanner scanner;
  private final SensitiveDataRedactor redactor;

  public RetrievedChunkCheck(InjectionScanner scanner, SensitiveDataRedactor redactor) {
    this.scanner = scanner;
    this.redactor = redactor;
  }

  public List<RetrievedChunk> apply(List<ChunkHit> hits, AccessFilter access) {
    return hits.stream().filter(hit -> isAllowed(hit, access)).map(this::screen).toList();
  }

  private static boolean isAllowed(ChunkHit hit, AccessFilter access) {
    return hit.tenantId() != null
        && hit.tenantId().equals(access.tenantId())
        && hit.sensitivityLabel() != null
        && access.sensitivityLabels().contains(hit.sensitivityLabel())
        && hit.allowedRoles() != null
        && hit.allowedRoles().stream().anyMatch(access.roles()::contains);
  }

  private RetrievedChunk screen(ChunkHit hit) {
    List<String> categories =
        scanner.scan(hit.text()).stream()
            .map(SignatureMatch::category)
            .distinct()
            .sorted()
            .toList();
    if (!categories.isEmpty()) {
      SECURITY.warn("event=chunk_withheld chunkId={} categories={}", hit.chunkId(), categories);
      return toChunk(hit, null, categories);
    }
    return toChunk(hit, redact(hit), List.of());
  }

  private String redact(ChunkHit hit) {
    RedactionResult result = redactor.redact(hit.text());
    if (!result.countsByType().isEmpty()) {
      SECURITY.info(
          "event=result_redacted chunkId={} counts={}", hit.chunkId(), result.countsByType());
    }
    return result.text();
  }

  /** A chunk is withheld exactly when it carries flags. */
  private static RetrievedChunk toChunk(ChunkHit hit, String text, List<String> flags) {
    return new RetrievedChunk(
        hit.chunkId(),
        hit.documentId(),
        hit.documentName(),
        hit.chunkIndex(),
        hit.pageNumber(),
        hit.lastPageNumber(),
        hit.startOffset(),
        hit.endOffset(),
        text,
        hit.score(),
        !flags.isEmpty(),
        flags);
  }
}
