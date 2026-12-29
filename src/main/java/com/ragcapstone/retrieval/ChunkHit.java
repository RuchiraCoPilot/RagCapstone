package com.ragcapstone.retrieval;

import java.util.List;
import java.util.UUID;

/** One row of the search: the chunk, its source document, its score and its access tags. */
public record ChunkHit(
    UUID chunkId,
    UUID documentId,
    String documentName,
    String text,
    double score,
    int chunkIndex,
    Integer pageNumber,
    Integer lastPageNumber,
    int startOffset,
    int endOffset,
    String tenantId,
    String sensitivityLabel,
    List<String> allowedRoles) {}
