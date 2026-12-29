package com.ragcapstone.retrieval;

/** A question that passed the checks: the text to embed (redacted) and its token count. */
public record GuardedQuery(String redactedText, int tokenCount) {}
