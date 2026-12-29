package com.ragcapstone.config;

import com.ragcapstone.ingest.EmbeddingModelDecorator;
import com.ragcapstone.ingest.FixedSizeBatchingStrategy;
import com.ragcapstone.ingest.Sleeper;
import org.springframework.ai.embedding.BatchingStrategy;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Embedding batches of a fixed size, and retries around every embedding model, in every profile.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(EmbeddingProperties.class)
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
