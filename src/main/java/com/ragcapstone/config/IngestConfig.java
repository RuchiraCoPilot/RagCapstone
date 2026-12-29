package com.ragcapstone.config;

import com.ragcapstone.web.RateLimiter;
import jakarta.validation.Validation;
import java.time.Clock;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.validation.ValidationBindHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.validation.beanvalidation.SpringValidatorAdapter;

/**
 * Typed settings of the upload feature, and a fail-fast check of {@code RAG_API_KEY}. Not needed in
 * MCP mode.
 *
 * <p>The check runs as a bean factory post-processor so it fires before Flyway or the data source
 * can fail for another reason first.
 */
@Configuration(proxyBeanMethods = false)
@Profile("!mcp")
@EnableConfigurationProperties({
  IngestProperties.class,
  EmbeddingProperties.class,
  RetentionProperties.class
})
public class IngestConfig {

  @Bean
  @ConditionalOnMissingBean
  Clock clock() {
    return Clock.systemUTC();
  }

  @Bean
  RateLimiter ipRateLimiter(IngestProperties props, Clock clock) {
    return new RateLimiter(props.rateLimitPerMinute(), props.rateLimitMaxIdentities(), clock);
  }

  @Bean
  RateLimiter keyRateLimiter(IngestProperties props, Clock clock) {
    return new RateLimiter(props.rateLimitPerMinute(), props.rateLimitMaxIdentities(), clock);
  }

  @Bean
  static BeanFactoryPostProcessor ragApiKeyValidator(Environment environment) {
    return beanFactory -> {
      SpringValidatorAdapter validator =
          new SpringValidatorAdapter(Validation.buildDefaultValidatorFactory().getValidator());
      Binder.get(environment)
          .bind(
              "rag.ingest",
              Bindable.of(IngestProperties.class),
              new ValidationBindHandler(validator));
    };
  }
}
