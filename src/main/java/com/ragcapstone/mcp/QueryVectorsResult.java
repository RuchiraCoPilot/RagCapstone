package com.ragcapstone.mcp;

import java.util.List;

/** What query_vectors returns. Field names are part of the tool's contract. */
public record QueryVectorsResult(
    QueryInfo query,
    int resultCount,
    String contentNotice,
    List<ResultView> results,
    long latencyMs,
    ErrorView error) {

  /** What was used to run the search; fields are null when not known. */
  public record QueryInfo(
      Integer tokenCount,
      Integer topK,
      Double similarityThreshold,
      String embeddingModel,
      Integer dimensions) {}

  /** One chunk; {@code text} is null when it was withheld. */
  public record ResultView(
      int rank,
      double score,
      String documentId,
      String documentName,
      int chunkIndex,
      Integer pageNumber,
      Integer lastPageNumber,
      int startOffset,
      int endOffset,
      String text,
      boolean withheld,
      List<String> flags) {}

  public record ErrorView(String code, String message) {}
}
