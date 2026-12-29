package com.ragcapstone.ingestion.screening;

import com.ragcapstone.config.ScreeningProperties;
import com.ragcapstone.ingestion.ChunkFlag;
import com.ragcapstone.ingestion.DocumentChunk;
import com.ragcapstone.ingestion.DocumentFlag;
import com.ragcapstone.ingestion.DocumentScreening;
import com.ragcapstone.ingestion.chunking.TokenCounter;
import com.ragcapstone.ingestion.loading.LoadedDocument;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Decides which documents and chunks to flag. Detect only: nothing is removed or quarantined here
 * (that is TKT-3, once storage exists), and nothing is logged here.
 */
@Service
public class DocumentScreeningService {

  private final InjectionScanner scanner;
  private final ScreeningProperties properties;
  private final TokenCounter tokens;

  public DocumentScreeningService(
      InjectionScanner scanner, ScreeningProperties properties, TokenCounter tokens) {
    this.scanner = scanner;
    this.properties = properties;
    this.tokens = tokens;
  }

  public DocumentScreening screenDocument(
      LoadedDocument document, String cleanedText, int invisibleCharactersRemoved) {
    Set<DocumentFlag> flags = EnumSet.noneOf(DocumentFlag.class);
    if (hasMatch(document.documentName())
        || document.metadata().values().stream().anyMatch(this::hasMatch)) {
      flags.add(DocumentFlag.INJECTION_PATTERN_IN_METADATA);
    }
    if (hasMatch(cleanedText)) {
      flags.add(DocumentFlag.INJECTION_PATTERN_IN_TEXT);
    }
    if (document.hiddenText().found() || invisibleCharactersRemoved > 0) {
      flags.add(DocumentFlag.HIDDEN_TEXT);
    }
    if (document.hiddenText().hiddenTexts().stream().anyMatch(this::hasMatch)) {
      flags.add(DocumentFlag.INJECTION_PATTERN_IN_TEXT);
    }
    return new DocumentScreening(!flags.isEmpty(), List.copyOf(flags), scanner.signatureVersion());
  }

  public List<DocumentChunk> screenChunks(List<DocumentChunk> chunks) {
    List<Set<ChunkFlag>> flags = new ArrayList<>();
    for (DocumentChunk chunk : chunks) {
      flags.add(chunkOwnFlags(chunk));
    }
    for (int i = 0; i + 1 < chunks.size(); i++) {
      if (boundaryMatches(chunks.get(i), chunks.get(i + 1))) {
        flags.get(i).add(ChunkFlag.BOUNDARY_INJECTION_PATTERN);
        flags.get(i + 1).add(ChunkFlag.BOUNDARY_INJECTION_PATTERN);
      }
    }
    List<DocumentChunk> screened = new ArrayList<>();
    for (int i = 0; i < chunks.size(); i++) {
      screened.add(chunks.get(i).withFlags(List.copyOf(flags.get(i))));
    }
    return screened;
  }

  private Set<ChunkFlag> chunkOwnFlags(DocumentChunk chunk) {
    Set<ChunkFlag> flags = EnumSet.noneOf(ChunkFlag.class);
    List<SignatureMatch> matches = scanner.scan(chunk.text());
    if (!matches.isEmpty()) {
      flags.add(ChunkFlag.INJECTION_PATTERN);
    }
    int matchedTokens = matches.stream().mapToInt(SignatureMatch::matchedTokenCount).sum();
    if (chunk.tokenCount() > 0
        && (double) matchedTokens / chunk.tokenCount() > properties.densityThreshold()) {
      flags.add(ChunkFlag.INJECTION_DENSITY);
    }
    return flags;
  }

  private boolean boundaryMatches(DocumentChunk first, DocumentChunk second) {
    int window = properties.boundaryWindowTokens();
    String joined =
        tokens.lastTokens(first.text(), window) + " " + tokens.firstTokens(second.text(), window);
    return hasMatch(joined);
  }

  private boolean hasMatch(String text) {
    return !scanner.scan(text).isEmpty();
  }
}
