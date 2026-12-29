package com.ragcapstone.retrieval;

/** A question, who may see the results, and optional per-call limits (null takes the default). */
public record RetrievalRequest(
    String query, AccessFilter access, Integer topK, Double similarityThreshold) {}
