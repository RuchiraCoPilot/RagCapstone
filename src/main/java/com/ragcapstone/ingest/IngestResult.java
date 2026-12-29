package com.ragcapstone.ingest;

import java.util.UUID;

/** The outcome of a successful upload. */
public record IngestResult(
    UUID documentId,
    String documentName,
    int chunkCount,
    int quarantinedChunkCount,
    boolean replaced,
    long latencyMs) {}
