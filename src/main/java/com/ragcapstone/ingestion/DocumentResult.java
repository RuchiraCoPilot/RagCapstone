package com.ragcapstone.ingestion;

import java.util.List;
import java.util.UUID;

/**
 * The outcome for one file. For a failed file, {@code documentId}, {@code screening} and {@code
 * redactions} are null and {@code chunks} is empty; {@code sha256} and {@code mediaType} are set
 * when they were known at the time of the failure.
 */
public record DocumentResult(
    String documentName,
    DocumentStatus status,
    String message,
    UUID documentId,
    String sha256,
    String mediaType,
    Integer pageCount,
    DocumentScreening screening,
    RedactionSummary redactions,
    List<DocumentChunk> chunks) {

  public DocumentResult {
    chunks = List.copyOf(chunks);
  }
}
