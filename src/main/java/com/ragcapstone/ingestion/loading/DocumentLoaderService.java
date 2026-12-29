package com.ragcapstone.ingestion.loading;

import com.ragcapstone.config.IngestionProperties;
import com.ragcapstone.ingestion.DocumentSource;
import com.ragcapstone.ingestion.screening.HiddenTextDetector;
import com.ragcapstone.ingestion.screening.HiddenTextFindings;
import com.ragcapstone.ingestion.screening.HiddenTextLimitExceededException;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.apache.tika.io.TikaInputStream;
import org.apache.tika.metadata.Metadata;
import org.apache.tika.parser.AutoDetectParser;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;

/**
 * Reads one file: hash, content-based type check against the allowlist, hidden-text inspection,
 * then a bounded, time-limited Tika parse. Failures are typed {@link DocumentLoadException}s that
 * never carry document content.
 */
@Service
public class DocumentLoaderService {

  /** Output key, then the Tika metadata keys to read it from, in order of preference. */
  private static final Map<String, List<String>> METADATA_KEYS =
      Map.of(
          "title", List.of("dc:title", "pdf:docinfo:title"),
          "creator", List.of("dc:creator", "meta:author", "pdf:docinfo:creator"),
          "subject", List.of("pdf:docinfo:subject", "dc:subject"),
          "description", List.of("dc:description"),
          "keywords", List.of("meta:keyword", "pdf:docinfo:keywords"),
          "comments", List.of("comment", "dc:comments"));

  private final AutoDetectParser parser;
  private final ThreadPoolTaskExecutor executor;
  private final HiddenTextDetector hiddenTextDetector;
  private final IngestionProperties properties;

  public DocumentLoaderService(
      AutoDetectParser parser,
      @Qualifier("tikaParseExecutor") ThreadPoolTaskExecutor executor,
      HiddenTextDetector hiddenTextDetector,
      IngestionProperties properties) {
    this.parser = parser;
    this.executor = executor;
    this.hiddenTextDetector = hiddenTextDetector;
    this.properties = properties;
  }

  public LoadedDocument load(DocumentSource source) {
    byte[] bytes = readBytes(source);
    String sha256 = sha256(bytes);
    String mediaType = detectMediaType(bytes, sha256);
    if (!SupportedMediaTypes.isSupported(mediaType)) {
      throw new UnsupportedDocumentTypeException(sha256, mediaType);
    }
    Parsed parsed = parseWithTimeout(bytes, sha256, mediaType);
    return new LoadedDocument(
        UUID.randomUUID(),
        source.name(),
        sha256,
        mediaType,
        SupportedMediaTypes.PDF.equals(mediaType),
        parsed.pages(),
        parsed.metadata(),
        parsed.hidden());
  }

  private static byte[] readBytes(DocumentSource source) {
    try {
      return source.content().getContentAsByteArray();
    } catch (IOException e) {
      throw new UnreadableDocumentException(null, null, e);
    }
  }

  private static String sha256(byte[] bytes) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is not available", e);
    }
  }

  private String detectMediaType(byte[] bytes, String sha256) {
    try (TikaInputStream in = TikaInputStream.get(bytes)) {
      return parser.getDetector().detect(in, new Metadata()).getBaseType().toString();
    } catch (IOException e) {
      throw new UnreadableDocumentException(sha256, null, e);
    }
  }

  private Parsed parseWithTimeout(byte[] bytes, String sha256, String mediaType) {
    Future<Parsed> future;
    try {
      future = executor.submit(() -> inspectAndParse(bytes, mediaType));
    } catch (TaskRejectedException e) {
      throw new UnreadableDocumentException(sha256, mediaType, e);
    }
    try {
      return future.get(properties.parseTimeout().toMillis(), TimeUnit.MILLISECONDS);
    } catch (TimeoutException e) {
      future.cancel(true);
      throw new UnreadableDocumentException(sha256, mediaType, e);
    } catch (InterruptedException e) {
      future.cancel(true);
      Thread.currentThread().interrupt();
      throw new UnreadableDocumentException(sha256, mediaType, e);
    } catch (ExecutionException e) {
      throw mapFailure(e, sha256, mediaType);
    }
  }

  private static DocumentLoadException mapFailure(
      Throwable failure, String sha256, String mediaType) {
    for (Throwable t = failure; t != null; t = t.getCause()) {
      if (t instanceof TextLimitExceededException
          || t instanceof HiddenTextLimitExceededException) {
        return new DocumentTooLargeException(sha256, mediaType);
      }
    }
    return new UnreadableDocumentException(sha256, mediaType, failure);
  }

  /**
   * Runs on the bounded parse pool under the same timeout as the parse: hidden-text inspection
   * first (a detector failure is an unreadable document; its text counts against the character
   * limit while it is collected), then the Tika parse.
   */
  private Parsed inspectAndParse(byte[] bytes, String mediaType) throws Exception {
    HiddenTextFindings hidden =
        hiddenTextDetector.detect(bytes, mediaType, properties.maxExtractedCharacters());
    Parsed parsed = parse(bytes);
    return new Parsed(parsed.pages(), parsed.metadata(), hidden);
  }

  private Parsed parse(byte[] bytes) throws Exception {
    PageTrackingContentHandler handler =
        new PageTrackingContentHandler(properties.maxExtractedCharacters());
    Metadata metadata = new Metadata();
    try (TikaInputStream in = TikaInputStream.get(bytes)) {
      parser.parse(in, handler, metadata, TikaParserConfig.newParseContext());
    }
    return new Parsed(handler.pages(), collectMetadata(metadata), HiddenTextFindings.NONE);
  }

  private static Map<String, String> collectMetadata(Metadata metadata) {
    Map<String, String> collected = new LinkedHashMap<>();
    for (Map.Entry<String, List<String>> entry : METADATA_KEYS.entrySet()) {
      for (String key : entry.getValue()) {
        String value = metadata.get(key);
        if (value != null && !value.isBlank()) {
          collected.put(entry.getKey(), value.strip());
          break;
        }
      }
    }
    return collected;
  }

  private record Parsed(
      List<String> pages, Map<String, String> metadata, HiddenTextFindings hidden) {}
}
