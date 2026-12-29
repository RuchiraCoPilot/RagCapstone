package com.ragcapstone.ingestion.chunking;

import java.util.List;
import java.util.UUID;

/** A document's cleaned, redacted text, ready to chunk, with where each PDF page starts. */
public record CleanedDocument(
    UUID documentId, String documentName, String text, boolean isPdf, List<PageStart> pageStarts) {

  /** The 1-based page number and the offset in {@code text} where it starts. */
  public record PageStart(int pageNumber, int startOffset) {}
}
