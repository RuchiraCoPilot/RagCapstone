package com.ragcapstone.ingest;

import com.ragcapstone.ingestion.ChunkFlag;
import com.ragcapstone.ingestion.DocumentChunk;
import com.ragcapstone.ingestion.DocumentFlag;
import com.ragcapstone.ingestion.DocumentResult;
import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * RAG-13. The whole upload is held when it has hidden text or an injection phrase in its metadata,
 * when every chunk is flagged, or when the document is flagged for a phrase in its text that no
 * chunk shows (screening disagrees with itself: fail closed). A phrase in the text that the
 * screening also pinned on chunks holds only those chunks, as the human chose at design time.
 */
@Component
@Profile("!mcp")
public class QuarantinePolicy {

  public QuarantineDecision decide(DocumentResult result) {
    List<DocumentChunk> chunks = result.chunks();
    List<DocumentChunk> flagged = chunks.stream().filter(DocumentChunk::flagged).toList();
    List<DocumentFlag> documentFlags = result.screening().flags();
    if (holdsWholeDocument(documentFlags, flagged.isEmpty())) {
      return new QuarantineDecision.Hold(documentFlags.stream().map(DocumentFlag::name).toList());
    }
    if (flagged.size() == chunks.size()) {
      return new QuarantineDecision.Hold(
          flagged.stream()
              .flatMap(chunk -> chunk.flags().stream())
              .map(ChunkFlag::name)
              .distinct()
              .toList());
    }
    return new QuarantineDecision.Store(
        chunks.stream().filter(chunk -> !chunk.flagged()).toList(), flagged);
  }

  private static boolean holdsWholeDocument(
      List<DocumentFlag> documentFlags, boolean noFlaggedChunk) {
    boolean onlyTextPhrase =
        documentFlags.stream().allMatch(flag -> flag == DocumentFlag.INJECTION_PATTERN_IN_TEXT);
    return !documentFlags.isEmpty() && (!onlyTextPhrase || noFlaggedChunk);
  }
}
