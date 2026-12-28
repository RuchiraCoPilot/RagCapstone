package com.ragcapstone.ingestion.redaction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.ragcapstone.ingestion.RedactionSummary;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SensitiveDataRedactorTest {

  private final SensitiveDataRedactor redactor = new SensitiveDataRedactor();

  private static String join(String... parts) {
    return String.join("", parts);
  }

  @Test
  void redactsEachPersonalDataTypeWithItsMarker() {
    RedactionResult email = redactor.redact("write to fake.user@example.com now");
    assertThat(email.text()).isEqualTo("write to [REDACTED:EMAIL] now");
    assertThat(email.countsByType()).isEqualTo(Map.of("EMAIL", 1));

    for (String phone : List.of("+1 415 555 0132", "(415) 555-0132", "+44 20 7946 0958")) {
      RedactionResult r = redactor.redact("call " + phone + " today");
      assertThat(r.text()).as(phone).isEqualTo("call [REDACTED:PHONE] today");
      assertThat(r.countsByType()).isEqualTo(Map.of("PHONE", 1));
    }

    RedactionResult card = redactor.redact("card 4111 1111 1111 1111 end");
    assertThat(card.text()).isEqualTo("card [REDACTED:CREDIT_CARD] end");
    assertThat(card.countsByType()).isEqualTo(Map.of("CREDIT_CARD", 1));

    RedactionResult ssn = redactor.redact("ssn 123-45-6789 end");
    assertThat(ssn.text()).isEqualTo("ssn [REDACTED:SSN] end");
    assertThat(ssn.countsByType()).isEqualTo(Map.of("SSN", 1));

    RedactionResult iban = redactor.redact("iban GB82 WEST 1234 5698 7654 32 end");
    assertThat(iban.text()).isEqualTo("iban [REDACTED:IBAN] end");
    assertThat(iban.countsByType()).isEqualTo(Map.of("IBAN", 1));

    RedactionResult many = redactor.redact("a@example.com and b@example.com");
    assertThat(many.countsByType()).isEqualTo(Map.of("EMAIL", 2));
  }

  @Test
  void keepsNumbersThatAreNotPersonalData() {
    String text = "4111 1111 1111 1112, 2024-12-24, order 1234567, version 3.5.16, 12 345";
    RedactionResult r = redactor.redact(text);
    assertThat(r.text()).isEqualTo(text);
    assertThat(r.countsByType()).isEmpty();
  }

  @Test
  void redactsKnownSecretFormats() {
    String ghp = join("ghp_", "x".repeat(36));
    String aws = join("AKIA", "TESTFAKE0000EXMP");
    String sk = join("sk-", "fakekeyfakekeyfakekey1234");
    String bearer = join("Bearer ", "fake-token-value-0123456789");
    String jwt = join("eyJ", "hbGciOiJub25l", ".", "eyJzdWIiOiJ0ZXN0", ".", "fakesignature");
    String pem = join("-----BEGIN ", "PRIVATE KEY", "-----");
    String url = "postgres://test-user:fake-pass@localhost/db";
    for (String secret : List.of(ghp, aws, sk, bearer, jwt, pem, url)) {
      RedactionResult r = redactor.redact("value " + secret + " end");
      assertThat(r.text()).as(secret).contains("[REDACTED:SECRET]");
      assertThat(r.text()).as(secret).doesNotContain(secret);
      assertThat(r.countsByType()).as(secret).isEqualTo(Map.of("SECRET", 1));
    }
    assertThat(redactor.redact("fake-pass").text()).isEqualTo("fake-pass");
    RedactionResult cred = redactor.redact(url);
    assertThat(cred.text()).doesNotContain("fake-pass");
  }

  @Test
  void redactsHighEntropyKeyValueSecretsOnly() {
    RedactionResult hit = redactor.redact("password = Zq9xL7mP2vR8tY4wK1nB6cD3");
    assertThat(hit.text()).isEqualTo("password = [REDACTED:SECRET]");
    assertThat(hit.countsByType()).isEqualTo(Map.of("SECRET", 1));

    String flat = "token = aaaaaaaaaaaaaaaaaaaaaaaa";
    assertThat(redactor.redact(flat).text()).isEqualTo(flat);
    String shortValue = "password = short";
    assertThat(redactor.redact(shortValue).text()).isEqualTo(shortValue);
  }

  @Test
  void entropyOfRepeatedCharacterIsZeroAndOfDistinctCharactersIsLog2N() {
    assertThat(SensitiveDataRedactor.entropyBitsPerChar("aaaaaaaa")).isZero();
    assertThat(SensitiveDataRedactor.entropyBitsPerChar("abcdefgh"))
        .isCloseTo(3.0, org.assertj.core.data.Offset.offset(1e-9));
  }

  @Test
  void markersAreTypedAndNeverBare() {
    RedactionResult r =
        redactor.redact("fake.user@example.com 123-45-6789 4111 1111 1111 1111 +1 415 555 0132");
    assertThat(r.text()).doesNotContain("[REDACTED]");
    assertThat(r.text()).containsPattern("\\[REDACTED:[A-Z_]+]");
  }

  @Test
  void sumAddsCountsAcrossPages() {
    RedactionResult a = redactor.redact("a@example.com");
    RedactionResult b = redactor.redact("b@example.com 123-45-6789");
    RedactionSummary sum = RedactionSummary.sum(List.of(a, b));
    assertThat(sum.countsByType()).isEqualTo(Map.of("EMAIL", 2, "SSN", 1));
    assertThat(RedactionSummary.sum(List.of()).countsByType()).isEmpty();
  }

  @Test
  void redactsPathologicalInputWithinATimeBoundWithoutErrors() {
    List<String> inputs =
        List.of(
            "x@" + "a.".repeat(2_000),
            "a".repeat(2_000_000),
            "a.".repeat(1_000_000),
            "eyJ".repeat(600_000),
            "a.".repeat(700_000) + "b");
    for (String input : inputs) {
      RedactionResult r =
          assertTimeoutPreemptively(Duration.ofSeconds(10), () -> redactor.redact(input));
      assertThat(r.text()).isNotNull();
    }
  }

  @Test
  void keepsRedactingEmailsAndUrlCredentialsAroundLongRuns() {
    String run = "a".repeat(5_000);
    RedactionResult r = redactor.redact(run + " write to fake.user@example.co.uk now " + run);
    assertThat(r.text()).contains("[REDACTED:EMAIL]").doesNotContain("fake.user");
    RedactionResult url = redactor.redact(run + " postgres://test-user:fake-pass@localhost/db");
    assertThat(url.text()).contains("[REDACTED:SECRET]").doesNotContain("fake-pass");
  }
}
