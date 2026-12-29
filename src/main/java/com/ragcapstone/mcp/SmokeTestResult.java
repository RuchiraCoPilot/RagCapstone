package com.ragcapstone.mcp;

import java.util.List;

/** What run_ingestion_test returns. Field names are part of the tool's contract. */
public record SmokeTestResult(
    boolean passed,
    String documentName,
    String documentId,
    Integer expectedChunkCount,
    Integer responseChunkCount,
    Integer storedChunkCount,
    Long latencyMs,
    List<Check> checks,
    String error) {

  public record Check(String name, boolean passed, String detail) {}

  public static SmokeTestResult failed(String documentName, String error) {
    return new SmokeTestResult(false, documentName, null, null, null, null, null, List.of(), error);
  }
}
