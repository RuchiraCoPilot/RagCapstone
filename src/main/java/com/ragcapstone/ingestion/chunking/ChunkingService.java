package com.ragcapstone.ingestion.chunking;

import com.ragcapstone.config.ChunkingProperties;
import com.ragcapstone.config.IngestionProperties;
import com.ragcapstone.ingestion.AccessTags;
import com.ragcapstone.ingestion.DocumentChunk;
import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;
import org.springframework.stereotype.Service;

/**
 * Splits cleaned text into chunks of at most the configured token count. A chunk ends at a sentence
 * or paragraph break where it can, at a word otherwise, and in the middle of an unbroken run only
 * as a last resort. The next chunk starts at a word, so neighbours overlap by at most the
 * configured number of tokens.
 */
@Service
public class ChunkingService {

  private final ChunkingProperties chunking;
  private final AccessTags access;
  private final TokenCounter tokens;

  public ChunkingService(
      ChunkingProperties chunking, IngestionProperties ingestion, TokenCounter tokens) {
    this.chunking = chunking;
    IngestionProperties.Access a = ingestion.access();
    this.access = new AccessTags(a.tenantId(), a.sensitivityLabel(), a.allowedRoles());
    this.tokens = tokens;
  }

  /** Chunks come back unflagged; screening sets the flags. */
  public List<DocumentChunk> chunk(CleanedDocument document) {
    String text = document.text();
    int lead = firstNonWhitespace(text, 0);
    int trailEnd = trailingEnd(text);
    if (lead >= trailEnd) {
      return List.of();
    }
    int[] boundaries = unitBoundaries(text, lead, trailEnd);
    List<DocumentChunk> chunks = new ArrayList<>();
    int start = lead;
    int previousEnd = lead;
    while (true) {
      int end = cutEnd(text, start, previousEnd, boundaries, trailEnd);
      chunks.add(build(document, chunks.size(), start, end));
      if (end >= trailEnd) {
        return chunks;
      }
      start = overlapStart(text, start, end);
      previousEnd = end;
    }
  }

  private DocumentChunk build(CleanedDocument document, int index, int start, int rawEnd) {
    String text = document.text();
    int end = rawEnd;
    while (end > start && Character.isWhitespace(text.charAt(end - 1))) {
      end--;
    }
    String chunkText = text.substring(start, end);
    Integer first = document.isPdf() ? pageOf(document, start) : null;
    Integer last = document.isPdf() ? pageOf(document, end - 1) : null;
    return new DocumentChunk(
        document.documentId(),
        document.documentName(),
        index,
        chunkText,
        start,
        end,
        first,
        last,
        tokens.count(chunkText),
        access,
        false,
        List.of());
  }

  private static Integer pageOf(CleanedDocument document, int offset) {
    List<CleanedDocument.PageStart> starts = document.pageStarts();
    if (starts.isEmpty()) {
      return null;
    }
    int page = starts.get(0).pageNumber();
    for (CleanedDocument.PageStart s : starts) {
      if (s.startOffset() <= offset) {
        page = s.pageNumber();
      }
    }
    return page;
  }

  // ---- where a chunk ends

  private int cutEnd(String text, int start, int previousEnd, int[] boundaries, int trailEnd) {
    int floor = Math.max(start, previousEnd);
    int unitEnd = largestFittingUnit(text, start, floor, boundaries);
    return unitEnd > 0 ? unitEnd : forcedCut(text, start, floor, trailEnd);
  }

  private int largestFittingUnit(String text, int start, int floor, int[] boundaries) {
    int low = firstIndexAbove(boundaries, floor);
    if (low >= boundaries.length || !fits(text, start, boundaries[low])) {
      return -1;
    }
    // Gallop outward from the first unit so the work follows the chunk's size, not the document's.
    int last = boundaries.length - 1;
    int step = 1;
    while (low + step <= last && fits(text, start, boundaries[low + step])) {
      low += step;
      step <<= 1;
    }
    int high = Math.min(low + step - 1, last);
    while (low < high) {
      int mid = (low + high + 1) >>> 1;
      if (fits(text, start, boundaries[mid])) {
        low = mid;
      } else {
        high = mid - 1;
      }
    }
    return boundaries[low];
  }

  private static int firstIndexAbove(int[] sorted, int value) {
    int low = 0;
    int high = sorted.length;
    while (low < high) {
      int mid = (low + high) >>> 1;
      if (sorted[mid] > value) {
        high = mid;
      } else {
        low = mid + 1;
      }
    }
    return low;
  }

  private boolean fits(String text, int start, int end) {
    return tokens.count(text.substring(start, end)) <= chunking.chunkSizeTokens();
  }

  /** No sentence fits: cut at the last word that fits, or inside an unbroken run. */
  private int forcedCut(String text, int start, int floor, int trailEnd) {
    int low = floor + Character.charCount(text.codePointAt(floor));
    int step = 1;
    int high = trailEnd;
    while (low + step < trailEnd) {
      int probe = avoidSurrogateSplit(text, low + step);
      if (probe > low && !fits(text, start, probe)) {
        high = low + step - 1;
        break;
      }
      low = Math.max(low, probe);
      step <<= 1;
    }
    while (low < high) {
      int mid = (low + high + 1) >>> 1;
      int probe = avoidSurrogateSplit(text, mid);
      if (probe <= low) {
        high = mid - 1;
      } else if (fits(text, start, probe)) {
        low = probe;
      } else {
        high = mid - 1;
      }
    }
    return isWordBoundary(text, low, trailEnd) ? low : lastWordBoundary(text, floor, low);
  }

  private static int avoidSurrogateSplit(String text, int cut) {
    boolean splits =
        cut < text.length()
            && Character.isHighSurrogate(text.charAt(cut - 1))
            && Character.isLowSurrogate(text.charAt(cut));
    return splits ? cut - 1 : cut;
  }

  private static boolean isWordBoundary(String text, int cut, int trailEnd) {
    return cut >= trailEnd
        || Character.isWhitespace(text.charAt(cut))
        || Character.isWhitespace(text.charAt(cut - 1));
  }

  private static int lastWordBoundary(String text, int floor, int cut) {
    for (int i = cut - 1; i > floor; i--) {
      if (Character.isWhitespace(text.charAt(i))) {
        return i;
      }
    }
    return cut;
  }

  // ---- where the next chunk starts

  private int overlapStart(String text, int start, int end) {
    List<Integer> wordStarts = wordStarts(text, start, end);
    int low = 0;
    int high = wordStarts.size();
    while (low < high) {
      int mid = (low + high) >>> 1;
      if (tokens.count(text.substring(wordStarts.get(mid), end)) <= chunking.overlapTokens()) {
        high = mid;
      } else {
        low = mid + 1;
      }
    }
    return low < wordStarts.size() ? wordStarts.get(low) : firstNonWhitespace(text, end);
  }

  private static List<Integer> wordStarts(String text, int start, int end) {
    List<Integer> starts = new ArrayList<>();
    for (int i = start + 1; i < end; i++) {
      if (!Character.isWhitespace(text.charAt(i)) && Character.isWhitespace(text.charAt(i - 1))) {
        starts.add(i);
      }
    }
    return starts;
  }

  // ---- text units

  private static int[] unitBoundaries(String text, int lead, int trailEnd) {
    TreeSet<Integer> boundaries = new TreeSet<>();
    BreakIterator sentences = BreakIterator.getSentenceInstance(Locale.ROOT);
    sentences.setText(text);
    for (int b = sentences.next(); b != BreakIterator.DONE; b = sentences.next()) {
      boundaries.add(b);
    }
    for (int i = lead; i < trailEnd; i++) {
      if (text.charAt(i) == '\n') {
        boundaries.add(i + 1);
      }
    }
    boundaries.add(trailEnd);
    return boundaries.stream()
        .filter(b -> b > lead && b <= trailEnd)
        .mapToInt(Integer::intValue)
        .toArray();
  }

  private static int firstNonWhitespace(String text, int from) {
    int i = from;
    while (i < text.length() && Character.isWhitespace(text.charAt(i))) {
      i++;
    }
    return i;
  }

  private static int trailingEnd(String text) {
    int end = text.length();
    while (end > 0 && Character.isWhitespace(text.charAt(end - 1))) {
      end--;
    }
    return end;
  }
}
