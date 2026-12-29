package com.ragcapstone.ingest;

import java.util.UUID;

/** Request and response shapes of the upload endpoint. */
public final class IngestDtos {

  private IngestDtos() {}

  /** What a successful upload returns. */
  public record IngestResponse(
      UUID documentId,
      String documentName,
      int chunkCount,
      int quarantinedChunkCount,
      boolean replaced,
      long latencyMs) {

    static IngestResponse from(IngestResult result) {
      return new IngestResponse(
          result.documentId(),
          result.documentName(),
          result.chunkCount(),
          result.quarantinedChunkCount(),
          result.replaced(),
          result.latencyMs());
    }
  }
}
