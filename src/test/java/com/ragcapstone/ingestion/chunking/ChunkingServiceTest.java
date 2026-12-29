package com.ragcapstone.ingestion.chunking;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragcapstone.config.ChunkingProperties;
import com.ragcapstone.ingestion.AccessTags;
import com.ragcapstone.ingestion.DocumentChunk;
import com.ragcapstone.support.TestProperties;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ChunkingServiceTest {

  private static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000042");

  private final TokenCounter counter = new TokenCounter();

  private ChunkingService service(ChunkingProperties properties) {
    return new ChunkingService(properties, TestProperties.ingestionDefaults(), counter);
  }

  private ChunkingService defaults() {
    return service(TestProperties.chunkingDefaults());
  }

  private static String prose(int sentences) {
    StringBuilder text = new StringBuilder();
    for (int i = 1; i <= sentences; i++) {
      text.append("Sentence number ")
          .append(i)
          .append(" describes topic ")
          .append(i)
          .append(" in plain words.");
      text.append(i % 10 == 0 ? "\n\n" : " ");
    }
    return text.toString().trim();
  }

  private static CleanedDocument plain(String text) {
    return new CleanedDocument(ID, "doc.html", text, false, List.of());
  }

  @Test
  void everyChunkIsWithinTheLimitAndNeighboursOverlapWithinTheSetting() {
    String text = prose(400);
    List<DocumentChunk> chunks = defaults().chunk(plain(text));
    assertThat(chunks).hasSizeGreaterThan(3);
    for (DocumentChunk c : chunks) {
      assertThat(c.tokenCount()).isLessThanOrEqualTo(512).isEqualTo(counter.count(c.text()));
    }
    for (int i = 1; i < chunks.size(); i++) {
      DocumentChunk a = chunks.get(i - 1);
      DocumentChunk b = chunks.get(i);
      assertThat(b.startOffset()).isGreaterThan(a.startOffset());
      assertThat(b.endOffset()).isGreaterThan(a.endOffset());
      assertThat(b.startOffset()).isLessThan(a.endOffset());
      assertThat(counter.count(text.substring(b.startOffset(), a.endOffset())))
          .isLessThanOrEqualTo(50);
      assertThat(Character.isWhitespace(text.charAt(b.startOffset() - 1))).isTrue();
    }
  }

  @Test
  void chunksEndAtSentenceBreaks() {
    String text = prose(400);
    List<DocumentChunk> chunks = defaults().chunk(plain(text));
    for (DocumentChunk c : chunks.subList(0, chunks.size() - 1)) {
      char last = text.charAt(c.endOffset() - 1);
      boolean followedByNewline = text.charAt(c.endOffset()) == '\n';
      assertThat(last == '.' || last == '!' || last == '?' || followedByNewline).isTrue();
    }
  }

  @Test
  void overridingSizeAndOverlapChangesTheResult() {
    String text = prose(400);
    List<DocumentChunk> base = defaults().chunk(plain(text));
    List<DocumentChunk> small = service(TestProperties.chunking(100, 10)).chunk(plain(text));
    assertThat(small.size()).isGreaterThan(base.size());
    for (DocumentChunk c : small) {
      assertThat(c.tokenCount()).isLessThanOrEqualTo(100);
    }
    for (int i = 1; i < small.size(); i++) {
      assertThat(
              counter.count(
                  text.substring(small.get(i).startOffset(), small.get(i - 1).endOffset())))
          .isLessThanOrEqualTo(10);
    }
  }

  @Test
  void textBetweenOffsetsEqualsTheChunkText() {
    String text = prose(300);
    for (DocumentChunk c : defaults().chunk(plain(text))) {
      assertThat(text.substring(c.startOffset(), c.endOffset())).isEqualTo(c.text());
    }
  }

  @Test
  void indexesAreConsecutiveFromZeroAndMetadataIsCopied() {
    List<DocumentChunk> chunks = defaults().chunk(plain(prose(300)));
    for (int i = 0; i < chunks.size(); i++) {
      DocumentChunk c = chunks.get(i);
      assertThat(c.chunkIndex()).isEqualTo(i);
      assertThat(c.documentId()).isEqualTo(ID);
      assertThat(c.documentName()).isEqualTo("doc.html");
      assertThat(c.access()).isEqualTo(new AccessTags("local", "internal", List.of("reader")));
      assertThat(c.flagged()).isFalse();
      assertThat(c.flags()).isEmpty();
    }
  }

  private static int pageOf(List<CleanedDocument.PageStart> starts, int offset) {
    int page = starts.get(0).pageNumber();
    for (CleanedDocument.PageStart s : starts) {
      if (s.startOffset() <= offset) {
        page = s.pageNumber();
      }
    }
    return page;
  }

  @Test
  void pdfChunksCarryFirstAndLastPage() {
    String text = prose(300);
    int second = text.indexOf("Sentence number 100 ");
    int third = text.indexOf("Sentence number 200 ");
    List<CleanedDocument.PageStart> starts =
        List.of(
            new CleanedDocument.PageStart(1, 0),
            new CleanedDocument.PageStart(2, second),
            new CleanedDocument.PageStart(3, third));
    List<DocumentChunk> chunks =
        defaults().chunk(new CleanedDocument(ID, "doc.pdf", text, true, starts));
    boolean spanning = false;
    boolean single = false;
    for (DocumentChunk c : chunks) {
      assertThat(c.pageNumber()).isEqualTo(pageOf(starts, c.startOffset()));
      assertThat(c.lastPageNumber()).isEqualTo(pageOf(starts, c.endOffset() - 1));
      spanning |= c.pageNumber() == 2 && c.lastPageNumber() == 3;
      single |= c.pageNumber().equals(c.lastPageNumber());
    }
    assertThat(spanning).isTrue();
    assertThat(single).isTrue();
  }

  @Test
  void nonPdfChunksHaveNullPages() {
    for (DocumentChunk c : defaults().chunk(plain(prose(100)))) {
      assertThat(c.pageNumber()).isNull();
      assertThat(c.lastPageNumber()).isNull();
    }
  }

  @Test
  void aSentenceLongerThanTheLimitIsCutAtWords() {
    String text = "alpha ".repeat(900).trim() + ".";
    List<DocumentChunk> chunks = defaults().chunk(plain(text));
    assertThat(chunks).hasSizeGreaterThan(1);
    assertThat(chunks.get(0).startOffset()).isZero();
    assertThat(chunks.get(chunks.size() - 1).endOffset()).isEqualTo(text.length());
    for (int i = 0; i < chunks.size(); i++) {
      DocumentChunk c = chunks.get(i);
      assertThat(c.tokenCount()).isLessThanOrEqualTo(512);
      if (i < chunks.size() - 1) {
        assertThat(Character.isWhitespace(text.charAt(c.endOffset()))).isTrue();
      }
      if (i > 0) {
        assertThat(c.startOffset()).isLessThanOrEqualTo(chunks.get(i - 1).endOffset());
      }
    }
  }

  private static String unbrokenRun(int length) {
    Random random = new Random(42);
    StringBuilder run = new StringBuilder();
    for (int i = 0; i < length; i++) {
      run.append((char) ('a' + random.nextInt(26)));
    }
    return run.toString();
  }

  @Test
  void unbrokenRunLongerThanLimitIsCutAndTerminates() {
    String text = unbrokenRun(3000);
    List<DocumentChunk> chunks = defaults().chunk(plain(text));
    assertThat(chunks).hasSizeGreaterThan(1);
    for (int i = 0; i < chunks.size(); i++) {
      assertThat(chunks.get(i).tokenCount()).isLessThanOrEqualTo(512);
      if (i > 0) {
        assertThat(chunks.get(i).endOffset()).isGreaterThan(chunks.get(i - 1).endOffset());
        assertThat(chunks.get(i).startOffset()).isGreaterThan(chunks.get(i - 1).startOffset());
      }
    }
    assertThat(chunks.get(chunks.size() - 1).endOffset()).isEqualTo(text.length());
  }

  @Test
  void cutsNeverSplitSurrogatePairs() {
    String text = "\uD83D\uDE00".repeat(1500);
    List<DocumentChunk> chunks = defaults().chunk(plain(text));
    assertThat(chunks).hasSizeGreaterThan(1);
    for (DocumentChunk c : chunks) {
      assertThat(Character.isLowSurrogate(text.charAt(c.startOffset()))).isFalse();
      assertThat(Character.isHighSurrogate(text.charAt(c.endOffset() - 1))).isFalse();
    }
    assertThat(chunks.get(chunks.size() - 1).endOffset()).isEqualTo(text.length());
  }

  @Test
  void emptyAndWhitespaceOnlyTextProduceNoChunks() {
    assertThat(defaults().chunk(plain(""))).isEmpty();
    assertThat(defaults().chunk(plain(" \n\t  \n"))).isEmpty();
  }

  @Test
  void shortTextProducesOneChunkCoveringIt() {
    String text = "  A short document. It has two sentences.  ";
    List<DocumentChunk> chunks = defaults().chunk(plain(text));
    assertThat(chunks).hasSize(1);
    assertThat(chunks.get(0).text()).isEqualTo("A short document. It has two sentences.");
    assertThat(chunks.get(0).startOffset()).isEqualTo(2);
    assertThat(chunks.get(0).endOffset()).isEqualTo(text.length() - 2);
  }

  /** Counts every character handed to the tokenizer, so the test needs no clock. */
  private static final class CountingTokenCounter extends TokenCounter {
    long characters;

    @Override
    public int count(String text) {
      characters += text.length();
      return super.count(text);
    }
  }

  @Test
  void tokenizingWorkGrowsWithTheLengthOfTheDocumentNotItsSquare() {
    // Per-chunk work is a constant number of chunk-sized probes; the old whole-document probes
    // cost about 96 and 280 characters tokenized per character of these two texts.
    assertTokenizingWork(prose(6_000), 40);
    assertTokenizingWork("word ".repeat(120_000).trim(), 200);
  }

  private static void assertTokenizingWork(String text, long maxCharactersPerCharacter) {
    CountingTokenCounter counting = new CountingTokenCounter();
    ChunkingService service =
        new ChunkingService(
            TestProperties.chunkingDefaults(), TestProperties.ingestionDefaults(), counting);
    List<DocumentChunk> chunks = service.chunk(plain(text));
    assertThat(chunks).hasSizeGreaterThan(50);
    assertThat(chunks.get(chunks.size() - 1).endOffset()).isEqualTo(text.length());
    assertThat(counting.characters).isLessThan(text.length() * maxCharactersPerCharacter);
  }
}
