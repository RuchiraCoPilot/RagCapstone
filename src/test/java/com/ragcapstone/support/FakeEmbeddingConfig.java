package com.ragcapstone.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** Replaces Gemini with the fake model and real sleeping with a recorder. */
@TestConfiguration(proxyBeanMethods = false)
public class FakeEmbeddingConfig {

  @Bean
  @Primary
  FakeEmbeddingModel fakeEmbeddingModel() {
    return new FakeEmbeddingModel();
  }

  @Bean
  @Primary
  RecordingSleeper recordingSleeper() {
    return new RecordingSleeper();
  }
}
