package com.ragcapstone.ingestion;

import java.util.List;

/** One result per input file, in input order. */
public record BatchProcessingResult(List<DocumentResult> documents) {

  public BatchProcessingResult {
    documents = List.copyOf(documents);
  }
}
