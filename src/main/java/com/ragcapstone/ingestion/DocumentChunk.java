package com.ragcapstone.ingestion;

import java.util.List;
import java.util.UUID;

/**
 * One chunk of a document, traceable to its source. Offsets are Java char indexes into the cleaned,
 * redacted text (start inclusive, end exclusive). Page numbers are 1-based and PDF only.
 */
public record DocumentChunk(
    UUID documentId,
    String documentName,
    int chunkIndex,
    String text,
    int startOffset,
    int endOffset,
    Integer pageNumber,
    Integer lastPageNumber,
    int tokenCount,
    AccessTags access,
    boolean flagged,
    List<ChunkFlag> flags) {

  public DocumentChunk {
    flags = List.copyOf(flags);
  }

  public DocumentChunk withFlags(List<ChunkFlag> newFlags) {
    return new DocumentChunk(
        documentId,
        documentName,
        chunkIndex,
        text,
        startOffset,
        endOffset,
        pageNumber,
        lastPageNumber,
        tokenCount,
        access,
        !newFlags.isEmpty(),
        newFlags);
  }
}
