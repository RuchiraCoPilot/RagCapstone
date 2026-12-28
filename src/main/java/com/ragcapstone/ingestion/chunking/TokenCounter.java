package com.ragcapstone.ingestion.chunking;

import com.knuddels.jtokkit.Encodings;
import com.knuddels.jtokkit.api.Encoding;
import com.knuddels.jtokkit.api.EncodingType;
import com.knuddels.jtokkit.api.IntArrayList;
import org.springframework.stereotype.Component;

/**
 * Counts cl100k_base tokens. Text such as {@code <|endoftext|>} is counted as ordinary text, never
 * as a special token.
 */
@Component
public class TokenCounter {

  private final Encoding encoding =
      Encodings.newLazyEncodingRegistry().getEncoding(EncodingType.CL100K_BASE);

  public int count(String text) {
    return encoding.countTokensOrdinary(text);
  }

  /** The text of the first {@code n} tokens, or the whole text when it has fewer. */
  public String firstTokens(String text, int n) {
    IntArrayList tokens = encoding.encodeOrdinary(text);
    if (tokens.size() <= n) {
      return text;
    }
    return encoding.decode(slice(tokens, 0, n));
  }

  /** The text of the last {@code n} tokens, or the whole text when it has fewer. */
  public String lastTokens(String text, int n) {
    IntArrayList tokens = encoding.encodeOrdinary(text);
    if (tokens.size() <= n) {
      return text;
    }
    return encoding.decode(slice(tokens, tokens.size() - n, tokens.size()));
  }

  private static IntArrayList slice(IntArrayList tokens, int from, int to) {
    IntArrayList part = new IntArrayList(to - from);
    for (int i = from; i < to; i++) {
      part.add(tokens.get(i));
    }
    return part;
  }
}
