package com.ragcapstone.ingestion.redaction;

import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Replaces personal data and secrets with typed markers such as {@code [REDACTED:EMAIL]}. Pattern
 * detection only; no value is ever logged or put in an exception.
 */
@Component
public class SensitiveDataRedactor {

  private static final Set<String> INVALID_SSN_AREAS = Set.of("000", "666");
  private static final double SECRET_MIN_ENTROPY = 4.0;
  private static final int SECRET_MIN_LENGTH = 20;

  private static final Pattern SECRET_FORMATS =
      Pattern.compile(
          "\\bsk-[A-Za-z0-9_-]{20,}"
              + "|\\bgh[pousr]_[A-Za-z0-9]{36,}"
              + "|\\b(?:AKIA|ASIA)[A-Z0-9]{16}\\b"
              + "|\\bBearer\\s+[A-Za-z0-9._~+/-]{16,}=*"
              + "|\\beyJ[A-Za-z0-9_-]{5,4096}\\.[A-Za-z0-9_-]{5,4096}\\.[A-Za-z0-9_-]{5,4096}"
              + "|-----BEGIN [A-Z ]*PRIVATE KEY-----[^\\n]*"
              + "|(?<![A-Za-z0-9+.-])[A-Za-z][A-Za-z0-9+.-]{0,31}://[^\\s:/@]+:[^\\s@/]+@\\S*");
  private static final Pattern KEY_VALUE =
      Pattern.compile(
          "(\\b(?:password|passwd|secret|token|api[_-]?key|key)\\s*[:=]\\s*[\"']?)([^\\s\"']{"
              + SECRET_MIN_LENGTH
              + ",})",
          Pattern.CASE_INSENSITIVE);
  private static final Pattern EMAIL =
      Pattern.compile(
          "(?<![A-Za-z0-9._%+-])[A-Za-z0-9._%+-]{1,64}@[A-Za-z0-9-]{1,63}"
              + "(?:\\.[A-Za-z0-9-]{1,63}){0,8}\\.[A-Za-z]{2,24}");
  private static final Pattern IBAN =
      Pattern.compile("\\b[A-Z]{2}\\d{2}(?: ?[A-Z0-9]{4}){2,7}(?: ?[A-Z0-9]{1,3})?\\b");
  private static final Pattern CARD = Pattern.compile("\\b(?:\\d[ -]?){12,18}\\d\\b");
  private static final Pattern SSN = Pattern.compile("\\b(\\d{3})-(\\d{2})-(\\d{4})\\b");
  private static final Pattern PHONE =
      Pattern.compile(
          "(?<![\\w.])(?:\\+\\d|\\(\\d{2,4}\\))[\\d ().-]{7,18}\\d|\\b\\d{3}[ .-]\\d{3}[ .-]\\d{4}\\b");

  public RedactionResult redact(String text) {
    Map<String, Integer> counts = new HashMap<>();
    String result = redactKeyValueAndFormats(text, counts);
    result = replace(result, EMAIL, "EMAIL", m -> true, counts);
    result = replace(result, IBAN, "IBAN", SensitiveDataRedactor::isValidIban, counts);
    result = replace(result, CARD, "CREDIT_CARD", SensitiveDataRedactor::isValidCard, counts);
    result = replace(result, SSN, "SSN", SensitiveDataRedactor::isPlausibleSsn, counts);
    result = replace(result, PHONE, "PHONE", SensitiveDataRedactor::isPhoneLength, counts);
    return new RedactionResult(result, counts);
  }

  /** Shannon entropy of the value's characters, in bits per character. */
  static double entropyBitsPerChar(String value) {
    if (value.isEmpty()) {
      return 0;
    }
    Map<Character, Integer> freq = new HashMap<>();
    for (char c : value.toCharArray()) {
      freq.merge(c, 1, Integer::sum);
    }
    double entropy = 0;
    for (int count : freq.values()) {
      double p = (double) count / value.length();
      entropy -= p * (Math.log(p) / Math.log(2));
    }
    return Math.abs(entropy);
  }

  private String redactKeyValueAndFormats(String text, Map<String, Integer> counts) {
    String formats = replace(text, SECRET_FORMATS, "SECRET", m -> true, counts);
    Matcher matcher = KEY_VALUE.matcher(formats);
    StringBuilder out = new StringBuilder();
    while (matcher.find()) {
      boolean secret = entropyBitsPerChar(matcher.group(2)) > SECRET_MIN_ENTROPY;
      String replacement = matcher.group(1) + (secret ? marker("SECRET") : matcher.group(2));
      matcher.appendReplacement(out, Matcher.quoteReplacement(replacement));
      if (secret) {
        counts.merge("SECRET", 1, Integer::sum);
      }
    }
    matcher.appendTail(out);
    return out.toString();
  }

  private static String replace(
      String text,
      Pattern pattern,
      String type,
      Predicate<String> valid,
      Map<String, Integer> counts) {
    Matcher matcher = pattern.matcher(text);
    StringBuilder out = new StringBuilder();
    while (matcher.find()) {
      String found = matcher.group();
      if (valid.test(found)) {
        matcher.appendReplacement(out, Matcher.quoteReplacement(marker(type)));
        counts.merge(type, 1, Integer::sum);
      } else {
        matcher.appendReplacement(out, Matcher.quoteReplacement(found));
      }
    }
    matcher.appendTail(out);
    return out.toString();
  }

  private static String marker(String type) {
    return "[REDACTED:" + type + "]";
  }

  private static boolean isValidCard(String candidate) {
    String digits = candidate.replaceAll("[ -]", "");
    if (digits.length() < 13 || digits.length() > 19) {
      return false;
    }
    int sum = 0;
    boolean doubleIt = false;
    for (int i = digits.length() - 1; i >= 0; i--) {
      int d = digits.charAt(i) - '0';
      if (doubleIt) {
        d *= 2;
        if (d > 9) {
          d -= 9;
        }
      }
      sum += d;
      doubleIt = !doubleIt;
    }
    return sum % 10 == 0;
  }

  private static boolean isValidIban(String candidate) {
    String compact = candidate.replace(" ", "");
    if (compact.length() < 15 || compact.length() > 34) {
      return false;
    }
    String rearranged = compact.substring(4) + compact.substring(0, 4);
    StringBuilder numeric = new StringBuilder();
    for (char c : rearranged.toCharArray()) {
      numeric.append(Character.isDigit(c) ? String.valueOf(c) : String.valueOf(c - 'A' + 10));
    }
    return new BigInteger(numeric.toString()).mod(BigInteger.valueOf(97)).intValue() == 1;
  }

  private static boolean isPlausibleSsn(String candidate) {
    String[] parts = candidate.split("-");
    return !INVALID_SSN_AREAS.contains(parts[0])
        && !parts[0].startsWith("9")
        && !"00".equals(parts[1])
        && !"0000".equals(parts[2]);
  }

  private static boolean isPhoneLength(String candidate) {
    int digits = (int) candidate.chars().filter(Character::isDigit).count();
    return digits >= 10 && digits <= 15;
  }
}
