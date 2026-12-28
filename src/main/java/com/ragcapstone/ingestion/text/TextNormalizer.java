package com.ragcapstone.ingestion.text;

import java.text.Normalizer;
import org.springframework.stereotype.Component;

/**
 * Brings extracted text to one form: NFC, {@code \n} line endings, and no control or invisible
 * characters (they can hide instructions from a human reader).
 */
@Component
public class TextNormalizer {

  public NormalizedText normalize(String raw) {
    String unixLines = raw.replace("\r\n", "\n").replace('\r', '\n');
    StringBuilder kept = new StringBuilder(unixLines.length());
    int removed = 0;
    for (int i = 0; i < unixLines.length(); ) {
      int cp = unixLines.codePointAt(i);
      i += Character.charCount(cp);
      if (isRemoved(cp)) {
        removed++;
      } else {
        kept.appendCodePoint(cp);
      }
    }
    return new NormalizedText(Normalizer.normalize(kept, Normalizer.Form.NFC), removed);
  }

  private static boolean isRemoved(int cp) {
    if (cp == '\n' || cp == '\t') {
      return false;
    }
    return Character.getType(cp) == Character.CONTROL || isInvisible(cp);
  }

  private static boolean isInvisible(int cp) {
    return (cp >= 0x200B && cp <= 0x200D)
        || cp == 0x2060
        || cp == 0xFEFF
        || cp == 0x00AD
        || (cp >= 0x202A && cp <= 0x202E)
        || (cp >= 0x2066 && cp <= 0x2069);
  }
}
