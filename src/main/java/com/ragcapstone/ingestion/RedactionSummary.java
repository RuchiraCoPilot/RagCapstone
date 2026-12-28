package com.ragcapstone.ingestion;

import com.ragcapstone.ingestion.redaction.RedactionResult;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Redaction counts by type for one document. */
public record RedactionSummary(Map<String, Integer> countsByType) {

  public RedactionSummary {
    countsByType = Map.copyOf(countsByType);
  }

  public static RedactionSummary sum(List<RedactionResult> results) {
    Map<String, Integer> total = new HashMap<>();
    for (RedactionResult result : results) {
      result.countsByType().forEach((type, count) -> total.merge(type, count, Integer::sum));
    }
    return new RedactionSummary(total);
  }
}
