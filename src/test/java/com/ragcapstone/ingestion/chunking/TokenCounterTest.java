package com.ragcapstone.ingestion.chunking;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class TokenCounterTest {

  private final TokenCounter counter = new TokenCounter();

  @Test
  void countsCl100kBaseTokens() {
    assertThat(counter.count("hello world")).isEqualTo(2);
    assertThat(counter.count("")).isZero();
  }

  @Test
  void specialTokenTextIsCountedAsOrdinaryText() {
    assertThat(counter.count("<|endoftext|>")).isGreaterThan(1);
  }

  @Test
  void firstAndLastTokensReturnTheEdgesOfTheText() {
    String text = "one two three four";
    assertThat(counter.firstTokens(text, 2)).startsWith("one");
    assertThat(counter.lastTokens(text, 2)).endsWith("four");
    assertThat(counter.firstTokens(text, 100)).isEqualTo(text);
    assertThat(counter.lastTokens(text, 100)).isEqualTo(text);
  }
}
