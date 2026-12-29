package com.ragcapstone.ingestion;

import com.ragcapstone.ingestion.chunking.ChunkingService;
import com.ragcapstone.ingestion.loading.DocumentLoadException;
import com.ragcapstone.ingestion.loading.DocumentLoaderService;
import com.ragcapstone.ingestion.loading.DocumentTooLargeException;
import com.ragcapstone.ingestion.loading.LoadedDocument;
import com.ragcapstone.ingestion.loading.UnsupportedDocumentTypeException;
import com.ragcapstone.ingestion.screening.DocumentScreeningService;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Turns a batch of files into screened, redacted, traceable chunks, in memory. A failure in one
 * file never stops the others. Nothing is stored, embedded or exposed over HTTP (TKT-3).
 *
 * <p>Logs carry IDs, names, statuses, counts and exception class names only. Document text,
 * metadata, redacted values and exception messages are never logged. Redaction counts and screening
 * decisions go to the {@code ragcapstone.security} logger.
 */
@Service
public class DocumentProcessingService {

  private static final Logger LOG = LoggerFactory.getLogger(DocumentProcessingService.class);
  private static final Logger SECURITY = LoggerFactory.getLogger("ragcapstone.security");

  private static final Failure UNREADABLE =
      new Failure(
          DocumentStatus.UNREADABLE,
          "'%s' could not be read (it may be corrupt or encrypted) and was skipped.");
  private static final Failure UNSUPPORTED =
      new Failure(
          DocumentStatus.UNSUPPORTED_TYPE,
          "'%s' is not a PDF, DOCX, PPTX or HTML file and was skipped.");
  private static final Failure TOO_LARGE =
      new Failure(
          DocumentStatus.TOO_LARGE, "'%s' has more text than the limit allows and was skipped.");
  private static final String EMPTY_MESSAGE =
      "No text could be extracted from '%s'; no chunks were produced.";

  private final DocumentLoaderService loader;
  private final DocumentCleaner cleaner;
  private final DocumentScreeningService screening;
  private final ChunkingService chunking;

  public DocumentProcessingService(
      DocumentLoaderService loader,
      DocumentCleaner cleaner,
      DocumentScreeningService screening,
      ChunkingService chunking) {
    this.loader = loader;
    this.cleaner = cleaner;
    this.screening = screening;
    this.chunking = chunking;
  }

  public BatchProcessingResult process(List<DocumentSource> sources) {
    List<DocumentResult> results = new ArrayList<>();
    for (DocumentSource source : sources) {
      results.add(processOne(source));
    }
    return new BatchProcessingResult(results);
  }

  private DocumentResult processOne(DocumentSource source) {
    long started = System.nanoTime();
    DocumentResult result;
    try {
      result = processLoaded(loader.load(source));
    } catch (DocumentLoadException e) {
      result = failure(source.name(), e);
      LOG.warn(
          "Skipped document name={} status={} exception={}",
          source.name(),
          result.status(),
          e.getClass().getSimpleName());
    } catch (RuntimeException e) {
      result = failed(source.name(), UNREADABLE, Identity.UNKNOWN);
      LOG.error(
          "Unexpected failure name={} status={} exception={}",
          source.name(),
          result.status(),
          e.getClass().getSimpleName());
    }
    LOG.info(
        "Processed document id={} name={} status={} chunks={} durationMs={}",
        result.documentId(),
        result.documentName(),
        result.status(),
        result.chunks().size(),
        (System.nanoTime() - started) / 1_000_000);
    return result;
  }

  private DocumentResult processLoaded(LoadedDocument loaded) {
    DocumentCleaner.Cleaned cleaned = cleaner.clean(loaded);
    logRedactions(loaded, cleaned.redactions());
    DocumentScreening decision =
        screening.screenDocument(
            loaded, cleaned.document().text(), cleaned.invisibleCharactersRemoved());
    List<DocumentChunk> chunks =
        cleaned.document().text().isBlank()
            ? List.of()
            : screening.screenChunks(chunking.chunk(cleaned.document()));
    logScreening(loaded, decision, chunks);
    if (chunks.isEmpty()) {
      String message = EMPTY_MESSAGE.formatted(loaded.documentName());
      return loadedResult(
          loaded, cleaned, new Outcome(DocumentStatus.EMPTY, message, decision, chunks));
    }
    String message = "Produced " + chunks.size() + " chunks.";
    return loadedResult(
        loaded, cleaned, new Outcome(DocumentStatus.CHUNKED, message, decision, chunks));
  }

  private static DocumentResult loadedResult(
      LoadedDocument loaded, DocumentCleaner.Cleaned cleaned, Outcome outcome) {
    return new DocumentResult(
        loaded.documentName(),
        outcome.status(),
        outcome.message(),
        loaded.documentId(),
        loaded.sha256(),
        loaded.mediaType(),
        loaded.pageCount(),
        outcome.decision(),
        cleaned.redactions(),
        outcome.chunks());
  }

  private static DocumentResult failure(String name, DocumentLoadException e) {
    Identity identity = new Identity(e.sha256(), e.mediaType());
    if (e instanceof UnsupportedDocumentTypeException) {
      return failed(name, UNSUPPORTED, identity);
    }
    if (e instanceof DocumentTooLargeException) {
      return failed(name, TOO_LARGE, identity);
    }
    return failed(name, UNREADABLE, identity);
  }

  private static DocumentResult failed(String name, Failure failure, Identity identity) {
    return new DocumentResult(
        name,
        failure.status(),
        failure.template().formatted(name),
        null,
        identity.sha256(),
        identity.mediaType(),
        null,
        null,
        null,
        List.of());
  }

  private static void logRedactions(LoadedDocument loaded, RedactionSummary redactions) {
    if (!redactions.countsByType().isEmpty()) {
      SECURITY.info(
          "Redacted values documentId={} sha256={} counts={}",
          loaded.documentId(),
          loaded.sha256(),
          redactions.countsByType());
    }
  }

  private static void logScreening(
      LoadedDocument loaded, DocumentScreening decision, List<DocumentChunk> chunks) {
    long flaggedChunks = chunks.stream().filter(DocumentChunk::flagged).count();
    SECURITY.info(
        "Screening decision documentId={} sha256={} flagged={} flags={} signatureVersion={} flaggedChunks={}",
        loaded.documentId(),
        loaded.sha256(),
        decision.flagged(),
        decision.flags(),
        decision.signatureVersion(),
        flaggedChunks);
  }

  /** The status and message template of a file that produced no result of its own. */
  private record Failure(DocumentStatus status, String template) {}

  /** What is known of a file that failed: its hash and media type, when it got that far. */
  private record Identity(String sha256, String mediaType) {
    static final Identity UNKNOWN = new Identity(null, null);
  }

  /** The status, message, screening decision and chunks of a document that was loaded. */
  private record Outcome(
      DocumentStatus status,
      String message,
      DocumentScreening decision,
      List<DocumentChunk> chunks) {}
}
