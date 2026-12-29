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

  /** Control characters and every invisible format character (zero-width, bidi, tag block, ...). */
  private static boolean isRemoved(int cp) {
    if (cp == '\n' || cp == '\t') {
      return false;
    }
    int type = Character.getType(cp);
    return type == Character.CONTROL || type == Character.FORMAT;
  }
}
