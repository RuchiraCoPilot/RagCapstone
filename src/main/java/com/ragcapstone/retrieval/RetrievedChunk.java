package com.ragcapstone.retrieval;

import java.util.List;
import java.util.UUID;

/** A chunk as returned to the caller; {@code text} is null when it was withheld. */
public record RetrievedChunk(
    UUID chunkId,
    UUID documentId,
    String documentName,
    int chunkIndex,
    Integer pageNumber,
    Integer lastPageNumber,
    int startOffset,
    int endOffset,
    String text,
    double score,
    boolean withheld,
    List<String> flags) {}
