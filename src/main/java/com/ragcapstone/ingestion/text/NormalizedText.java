package com.ragcapstone.ingestion.text;

/** Cleaned text and the number of characters removed while cleaning it. */
public record NormalizedText(String text, int removedCount) {}
