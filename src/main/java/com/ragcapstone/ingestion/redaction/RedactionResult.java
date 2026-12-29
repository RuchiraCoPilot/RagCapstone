package com.ragcapstone.ingestion.redaction;

import java.util.Map;

/** Redacted text and how many values of each type were replaced. Types with no hits are absent. */
public record RedactionResult(String text, Map<String, Integer> countsByType) {

  public RedactionResult {
    countsByType = Map.copyOf(countsByType);
  }
}
