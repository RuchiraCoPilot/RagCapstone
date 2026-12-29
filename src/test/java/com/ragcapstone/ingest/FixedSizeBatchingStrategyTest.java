package com.ragcapstone.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;

class FixedSizeBatchingStrategyTest {

  private static List<Document> docs(int n) {
    return IntStream.range(0, n).mapToObj(i -> new Document("doc-" + i)).toList();
  }

  @Test
  void splitsIntoFixedBatchesKeepingOrder() {
    FixedSizeBatchingStrategy strategy = new FixedSizeBatchingStrategy(2);
    List<List<Document>> five = strategy.batch(docs(5));
    assertThat(five.stream().map(List::size)).containsExactly(2, 2, 1);
    assertThat(five.stream().flatMap(List::stream).map(Document::getText))
        .containsExactly("doc-0", "doc-1", "doc-2", "doc-3", "doc-4");
    assertThat(strategy.batch(docs(4)).stream().map(List::size)).containsExactly(2, 2);
    assertThat(strategy.batch(List.of())).isEmpty();
  }
}
