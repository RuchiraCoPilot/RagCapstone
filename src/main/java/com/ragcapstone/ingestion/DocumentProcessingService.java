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

  private static final String UNREADABLE_MESSAGE =
      "'%s' could not be read (it may be corrupt or encrypted) and was skipped.";
  private static final String UNSUPPORTED_MESSAGE =
      "'%s' is not a PDF, DOCX, PPTX or HTML file and was skipped.";
  private static final String TOO_LARGE_MESSAGE =
      "'%s' has more text than the limit allows and was skipped.";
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
      result = unreadable(source.name(), null, null);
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
      return loadedResult(
          loaded,
          DocumentStatus.EMPTY,
          EMPTY_MESSAGE.formatted(loaded.documentName()),
          decision,
          cleaned,
          chunks);
    }
    String message = "Produced " + chunks.size() + " chunks.";
    return loadedResult(loaded, DocumentStatus.CHUNKED, message, decision, cleaned, chunks);
  }

  private static DocumentResult loadedResult(
      LoadedDocument loaded,
      DocumentStatus status,
      String message,
      DocumentScreening decision,
      DocumentCleaner.Cleaned cleaned,
      List<DocumentChunk> chunks) {
    return new DocumentResult(
        loaded.documentName(),
        status,
        message,
        loaded.documentId(),
        loaded.sha256(),
        loaded.mediaType(),
        loaded.pageCount(),
        decision,
        cleaned.redactions(),
        chunks);
  }

  private static DocumentResult failure(String name, DocumentLoadException e) {
    if (e instanceof UnsupportedDocumentTypeException) {
      return failed(
          name, DocumentStatus.UNSUPPORTED_TYPE, UNSUPPORTED_MESSAGE, e.sha256(), e.mediaType());
    }
    if (e instanceof DocumentTooLargeException) {
      return failed(name, DocumentStatus.TOO_LARGE, TOO_LARGE_MESSAGE, e.sha256(), e.mediaType());
    }
    return unreadable(name, e.sha256(), e.mediaType());
  }

  private static DocumentResult unreadable(String name, String sha256, String mediaType) {
    return failed(name, DocumentStatus.UNREADABLE, UNREADABLE_MESSAGE, sha256, mediaType);
  }

  private static DocumentResult failed(
      String name, DocumentStatus status, String template, String sha256, String mediaType) {
    return new DocumentResult(
        name,
        status,
        template.formatted(name),
        null,
        sha256,
        mediaType,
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
}
