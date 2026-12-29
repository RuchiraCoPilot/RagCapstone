package com.ragcapstone.ingest;

import static com.ragcapstone.support.IngestTestData.chunk;
import static com.ragcapstone.support.IngestTestData.result;
import static org.assertj.core.api.Assertions.assertThat;

import com.ragcapstone.ingestion.ChunkFlag;
import com.ragcapstone.ingestion.DocumentChunk;
import com.ragcapstone.ingestion.DocumentFlag;
import java.util.List;
import org.junit.jupiter.api.Test;

class QuarantinePolicyTest {

  private final QuarantinePolicy policy = new QuarantinePolicy();

  @Test
  void documentLevelFlagHoldsTheWholeUpload() {
    List<DocumentChunk> clean = List.of(chunk(0, "a", List.of()), chunk(1, "b", List.of()));
    QuarantineDecision decision =
        policy.decide(result("d.pdf", clean, List.of(DocumentFlag.HIDDEN_TEXT)));
    assertThat(decision)
        .isInstanceOfSatisfying(
            QuarantineDecision.Hold.class,
            hold -> assertThat(hold.flags()).containsExactly("HIDDEN_TEXT"));
  }

  @Test
  void metadataPhraseHoldsTheWholeUploadEvenWithFlaggedChunks() {
    List<DocumentChunk> chunks =
        List.of(chunk(0, "a", List.of()), chunk(1, "b", List.of(ChunkFlag.INJECTION_PATTERN)));
    assertThat(
            policy.decide(
                result("d.pdf", chunks, List.of(DocumentFlag.INJECTION_PATTERN_IN_METADATA))))
        .isInstanceOf(QuarantineDecision.Hold.class);
  }

  @Test
  void textPhraseWithoutAnyFlaggedChunkHoldsTheWholeUpload() {
    List<DocumentChunk> clean = List.of(chunk(0, "a", List.of()), chunk(1, "b", List.of()));
    assertThat(
            policy.decide(result("d.pdf", clean, List.of(DocumentFlag.INJECTION_PATTERN_IN_TEXT))))
        .isInstanceOfSatisfying(
            QuarantineDecision.Hold.class,
            hold -> assertThat(hold.flags()).containsExactly("INJECTION_PATTERN_IN_TEXT"));
  }

  @Test
  void textPhraseThatScreeningPinnedOnOneChunkHoldsOnlyThatChunk() {
    DocumentChunk c0 = chunk(0, "a", List.of());
    DocumentChunk c1 = chunk(1, "b", List.of(ChunkFlag.INJECTION_PATTERN));
    assertThat(
            policy.decide(
                result("d.pdf", List.of(c0, c1), List.of(DocumentFlag.INJECTION_PATTERN_IN_TEXT))))
        .isInstanceOfSatisfying(
            QuarantineDecision.Store.class,
            store -> {
              assertThat(store.clean()).containsExactly(c0);
              assertThat(store.flagged()).containsExactly(c1);
            });
  }

  @Test
  void everyChunkFlaggedHoldsTheWholeUpload() {
    List<DocumentChunk> all =
        List.of(
            chunk(0, "a", List.of(ChunkFlag.INJECTION_PATTERN)),
            chunk(1, "b", List.of(ChunkFlag.INJECTION_DENSITY, ChunkFlag.INJECTION_PATTERN)));
    assertThat(policy.decide(result("d.pdf", all)))
        .isInstanceOfSatisfying(
            QuarantineDecision.Hold.class,
            hold ->
                assertThat(hold.flags())
                    .containsExactlyInAnyOrder("INJECTION_PATTERN", "INJECTION_DENSITY"));
  }

  @Test
  void someFlaggedChunksAreSplitOut() {
    DocumentChunk c0 = chunk(0, "a", List.of());
    DocumentChunk c1 = chunk(1, "b", List.of(ChunkFlag.INJECTION_PATTERN));
    DocumentChunk c2 = chunk(2, "c", List.of());
    assertThat(policy.decide(result("d.pdf", List.of(c0, c1, c2))))
        .isInstanceOfSatisfying(
            QuarantineDecision.Store.class,
            store -> {
              assertThat(store.clean()).containsExactly(c0, c2);
              assertThat(store.flagged()).containsExactly(c1);
            });
  }

  @Test
  void cleanDocumentIsStoredWhole() {
    List<DocumentChunk> all = List.of(chunk(0, "a", List.of()), chunk(1, "b", List.of()));
    assertThat(policy.decide(result("d.pdf", all)))
        .isInstanceOfSatisfying(
            QuarantineDecision.Store.class,
            store -> {
              assertThat(store.clean()).containsExactlyElementsOf(all);
              assertThat(store.flagged()).isEmpty();
            });
  }
}
