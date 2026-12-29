package com.ragcapstone.ingest;

import java.util.UUID;

/** What one upload stored: the stable document ID and the counts that were committed. */
public record StoredDocument(
    UUID documentId, boolean replaced, int chunkCount, int quarantinedChunkCount) {}
