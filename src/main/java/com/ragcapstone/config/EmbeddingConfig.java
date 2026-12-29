package com.ragcapstone.config;

import com.ragcapstone.ingest.EmbeddingModelDecorator;
import com.ragcapstone.ingest.FixedSizeBatchingStrategy;
import com.ragcapstone.ingest.Sleeper;
import org.springframework.ai.embedding.BatchingStrategy;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/** Embedding batches of a fixed size, and retries around every embedding model. */
@Configuration(proxyBeanMethods = false)
@Profile("!mcp")
public class EmbeddingConfig {

  @Bean
  static EmbeddingModelDecorator embeddingModelDecorator(
      ObjectProvider<EmbeddingProperties> properties, ObjectProvider<Sleeper> sleeper) {
    return new EmbeddingModelDecorator(properties, sleeper);
  }

  @Bean
  BatchingStrategy fixedSizeBatchingStrategy(EmbeddingProperties properties) {
    return new FixedSizeBatchingStrategy(properties.batchSize());
  }
}
