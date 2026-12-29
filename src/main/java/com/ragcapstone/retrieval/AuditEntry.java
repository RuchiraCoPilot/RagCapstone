package com.ragcapstone.retrieval;

import java.util.List;

/**
 * What one retrieval call did. {@code topK} and {@code similarityThreshold} are the resolved
 * values, or the raw ones when validation failed; {@code request.access()} may be null.
 */
public record AuditEntry(
    String caller,
    RetrievalRequest request,
    Integer topK,
    Double similarityThreshold,
    String embeddingModel,
    AuditOutcome outcome,
    List<RetrievedChunk> chunks,
    long latencyMs) {}
