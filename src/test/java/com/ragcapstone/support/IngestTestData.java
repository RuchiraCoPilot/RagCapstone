package com.ragcapstone.support;

import com.ragcapstone.ingestion.AccessTags;
import com.ragcapstone.ingestion.ChunkFlag;
import com.ragcapstone.ingestion.DocumentChunk;
import com.ragcapstone.ingestion.DocumentFlag;
import com.ragcapstone.ingestion.DocumentResult;
import com.ragcapstone.ingestion.DocumentScreening;
import com.ragcapstone.ingestion.DocumentStatus;
import com.ragcapstone.ingestion.RedactionSummary;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

/** Hand-built chunks and results for tests that call the storage layer directly. */
public final class IngestTestData {

  public static final AccessTags ACCESS = new AccessTags("local", "internal", List.of("reader"));

  private IngestTestData() {}

  public static DocumentChunk chunk(int index, String text, List<ChunkFlag> flags) {
    return new DocumentChunk(
        UUID.randomUUID(),
        "ignored-name.pdf",
        index,
        text,
        index * 100,
        index * 100 + text.length(),
        null,
        null,
        text.length() / 4 + 1,
        ACCESS,
        !flags.isEmpty(),
        flags);
  }

  public static List<DocumentChunk> chunks(int count, String prefix) {
    return IntStream.range(0, count)
        .mapToObj(i -> chunk(i, prefix + " chunk " + i, List.of()))
        .toList();
  }

  public static DocumentResult result(String name, List<DocumentChunk> chunks) {
    return result(name, chunks, List.of());
  }

  public static DocumentResult result(
      String name, List<DocumentChunk> chunks, List<DocumentFlag> documentFlags) {
    return new DocumentResult(
        name,
        DocumentStatus.CHUNKED,
        "Produced " + chunks.size() + " chunks.",
        UUID.randomUUID(),
        "sha-" + name,
        "application/pdf",
        3,
        new DocumentScreening(!documentFlags.isEmpty(), documentFlags, "v1"),
        new RedactionSummary(Map.of()),
        chunks);
  }
}
