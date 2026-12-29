package com.ragcapstone.ingest;

import java.util.ArrayList;
import java.util.List;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.BatchingStrategy;

/** Splits documents into consecutive batches of at most {@code batchSize}, keeping their order. */
public class FixedSizeBatchingStrategy implements BatchingStrategy {

  private final int batchSize;

  public FixedSizeBatchingStrategy(int batchSize) {
    this.batchSize = batchSize;
  }

  @Override
  public List<List<Document>> batch(List<Document> documents) {
    List<List<Document>> batches = new ArrayList<>();
    for (int start = 0; start < documents.size(); start += batchSize) {
      int end = Math.min(start + batchSize, documents.size());
      batches.add(List.copyOf(documents.subList(start, end)));
    }
    return batches;
  }
}
