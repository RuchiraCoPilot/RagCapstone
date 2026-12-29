package com.ragcapstone.retrieval;

import java.util.List;

/** The chunks found for a question, best first, with what was used to find them. */
public record RetrievalResult(
    List<RetrievedChunk> chunks,
    int queryTokenCount,
    int topK,
    double similarityThreshold,
    String embeddingModel,
    int dimensions,
    long latencyMs) {}
