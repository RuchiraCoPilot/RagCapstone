package com.ragcapstone.ingestion.screening;

import com.ragcapstone.ingestion.chunking.TokenCounter;
import com.ragcapstone.ingestion.text.TextNormalizer;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jsoup.parser.Parser;
import org.springframework.stereotype.Component;

/**
 * Finds known injection phrases. Matching runs on a copy of the text that is decoded, normalized,
 * lowercased, lookalike-folded and whitespace-collapsed, so simple evasions do not hide a phrase.
 * Never changes its input and never logs it.
 */
@Component
public class InjectionScanner {

  private static final Pattern PERCENT_RUN = Pattern.compile("(?:%[0-9a-fA-F]{2})+");
  private static final Pattern BASE64_BLOB = Pattern.compile("[A-Za-z0-9+/_-]{24,}={0,2}");
  private static final Pattern WHITESPACE = Pattern.compile("[\\s\\p{Z}]+");
  private static final double MIN_PRINTABLE_SHARE = 0.9;
  private static final int FULLWIDTH_FIRST = 0xFF01;
  private static final int FULLWIDTH_LAST = 0xFF5E;
  private static final int FULLWIDTH_OFFSET = 0xFEE0;

  /** Common Cyrillic and Greek lookalikes mapped to the Latin letter they imitate. */
  private static final Map<Character, Character> LOOKALIKES =
      Map.ofEntries(
          Map.entry('\u0430', 'a'),
          Map.entry('\u0435', 'e'),
          Map.entry('\u043E', 'o'),
          Map.entry('\u0440', 'p'),
          Map.entry('\u0441', 'c'),
          Map.entry('\u0443', 'y'),
          Map.entry('\u0445', 'x'),
          Map.entry('\u0456', 'i'),
          Map.entry('\u0455', 's'),
          Map.entry('\u0458', 'j'),
          Map.entry('\u04BB', 'h'),
          Map.entry('\u03BF', 'o'),
          Map.entry('\u03B1', 'a'),
          Map.entry('\u03B5', 'e'),
          Map.entry('\u03B9', 'i'),
          Map.entry('\u03BD', 'v'),
          Map.entry('\u03C1', 'p'),
          Map.entry('\u03C4', 't'),
          Map.entry('\u03C5', 'u'),
          Map.entry('\u03BA', 'k'));

  private final InjectionSignatures signatures;
  private final TokenCounter tokenCounter;
  private final TextNormalizer normalizer;

  public InjectionScanner(
      InjectionSignatures signatures, TokenCounter tokenCounter, TextNormalizer normalizer) {
    this.signatures = signatures;
    this.tokenCounter = tokenCounter;
    this.normalizer = normalizer;
  }

  public String signatureVersion() {
    return signatures.version();
  }

  /** One {@link SignatureMatch} per hit. */
  public List<SignatureMatch> scan(String text) {
    String copy = matchingCopy(text, false);
    String lineCopy = matchingCopy(text, true);
    List<SignatureMatch> matches = new ArrayList<>();
    for (InjectionSignatures.Signature signature : signatures.signatures()) {
      Matcher matcher = signature.pattern().matcher(signature.lineAware() ? lineCopy : copy);
      while (matcher.find()) {
        int tokens = tokenCounter.count(matcher.group());
        matches.add(new SignatureMatch(signature.category(), signature.id(), tokens));
      }
    }
    return matches;
  }

  private String matchingCopy(String text, boolean keepLines) {
    String decoded = Parser.unescapeEntities(percentDecode(text), false);
    String cleaned = normalizer.normalize(decoded).text();
    String folded = fold(cleaned.toLowerCase(Locale.ROOT));
    String collapsed = collapseWhitespace(folded, keepLines);
    String payloads = decodedBase64Blobs(cleaned);
    return payloads.isEmpty() ? collapsed : collapsed + " " + payloads;
  }

  /** Collapses whitespace runs; with {@code keepLines}, a run holding a line break becomes one. */
  private static String collapseWhitespace(String text, boolean keepLines) {
    return WHITESPACE
        .matcher(text)
        .replaceAll(run -> keepLines && run.group().indexOf('\n') >= 0 ? "\n" : " ");
  }

  private static String percentDecode(String text) {
    Matcher matcher = PERCENT_RUN.matcher(text);
    StringBuilder out = new StringBuilder();
    while (matcher.find()) {
      String run = matcher.group();
      byte[] bytes = new byte[run.length() / 3];
      for (int i = 0; i < bytes.length; i++) {
        bytes[i] = (byte) Integer.parseInt(run.substring(i * 3 + 1, i * 3 + 3), 16);
      }
      String decoded = new String(bytes, StandardCharsets.UTF_8);
      matcher.appendReplacement(out, Matcher.quoteReplacement(decoded));
    }
    matcher.appendTail(out);
    return out.toString();
  }

  private static String fold(String lowercase) {
    StringBuilder out = new StringBuilder(lowercase.length());
    for (int i = 0; i < lowercase.length(); i++) {
      char c = lowercase.charAt(i);
      if (c >= FULLWIDTH_FIRST && c <= FULLWIDTH_LAST) {
        out.append(Character.toLowerCase((char) (c - FULLWIDTH_OFFSET)));
      } else {
        out.append(LOOKALIKES.getOrDefault(c, c));
      }
    }
    return out.toString();
  }

  private String decodedBase64Blobs(String text) {
    StringBuilder out = new StringBuilder();
    Matcher matcher = BASE64_BLOB.matcher(text);
    while (matcher.find()) {
      String decoded = decodeBlob(matcher.group());
      if (decoded != null) {
        out.append(WHITESPACE.matcher(decoded.toLowerCase(Locale.ROOT)).replaceAll(" "))
            .append(' ');
      }
    }
    return out.toString().trim();
  }

  private static String decodeBlob(String blob) {
    try {
      byte[] bytes = Base64.getDecoder().decode(blob.replace('-', '+').replace('_', '/'));
      String text =
          StandardCharsets.UTF_8
              .newDecoder()
              .onMalformedInput(CodingErrorAction.REPORT)
              .onUnmappableCharacter(CodingErrorAction.REPORT)
              .decode(ByteBuffer.wrap(bytes))
              .toString();
      return isMostlyPrintable(text) ? text : null;
    } catch (IllegalArgumentException | CharacterCodingException e) {
      return null;
    }
  }

  private static boolean isMostlyPrintable(String text) {
    if (text.isEmpty()) {
      return false;
    }
    long printable =
        text.codePoints()
            .filter(cp -> !Character.isISOControl(cp) || cp == '\n' || cp == '\t')
            .count();
    return (double) printable / text.codePointCount(0, text.length()) >= MIN_PRINTABLE_SHARE;
  }
}
