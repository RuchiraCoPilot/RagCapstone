package com.ragcapstone.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;

class GeminiKeyPresentTest {

  @Configuration(proxyBeanMethods = false)
  static class Probe {
    @Bean
    @Conditional(GeminiKeyPresent.class)
    String marker() {
      return "on";
    }
  }

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner().withUserConfiguration(Probe.class);

  @Test
  void matchesWhenTheKeyHasText() {
    runner
        .withPropertyValues("GEMINI_API_KEY=AIzaSy-test")
        .run(c -> assertThat(c).hasBean("marker"));
  }

  @Test
  void doesNotMatchWhenTheKeyIsMissingEmptyOrBlank() {
    runner.run(c -> assertThat(c).doesNotHaveBean("marker"));
    runner.withPropertyValues("GEMINI_API_KEY=").run(c -> assertThat(c).doesNotHaveBean("marker"));
    runner
        .withPropertyValues("GEMINI_API_KEY=   ")
        .run(c -> assertThat(c).doesNotHaveBean("marker"));
  }

  @Test
  void aKeyWithQuotesNeitherBreaksStartupNorLeaksIntoAnError() {
    runner
        .withPropertyValues("GEMINI_API_KEY='AIza-quoted-secret'")
        .run(c -> {
          assertThat(c).hasNotFailed();
          assertThat(c).hasBean("marker");
        });
    runner.withPropertyValues("GEMINI_API_KEY=it's").run(c -> assertThat(c).hasNotFailed());
  }
}
