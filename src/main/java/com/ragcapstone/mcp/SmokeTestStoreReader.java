package com.ragcapstone.mcp;

import java.util.UUID;

/** Reads back what an upload stored, so the smoke test can check the app's answer. */
public interface SmokeTestStoreReader {

  int storedChunkCount(UUID documentId);

  int chunksWith768Dimensions(UUID documentId);
}
