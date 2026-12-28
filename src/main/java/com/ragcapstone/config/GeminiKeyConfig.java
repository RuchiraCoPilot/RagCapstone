package com.ragcapstone.config;

import jakarta.validation.Validation;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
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
 * Fails fast when the Gemini API key is missing. Not needed in MCP mode.
 *
 * <p>The check runs as a bean factory post-processor so it fires before any other bean (Flyway, the
 * data source, Spring AI) is created and can fail for a different reason first.
 */
@Configuration(proxyBeanMethods = false)
@Profile("!mcp")
@EnableConfigurationProperties(GeminiProperties.class)
public class GeminiKeyConfig {

  @Bean
  static BeanFactoryPostProcessor geminiKeyValidator(Environment environment) {
    return beanFactory -> {
      SpringValidatorAdapter validator =
          new SpringValidatorAdapter(Validation.buildDefaultValidatorFactory().getValidator());
      Binder.get(environment)
          .bind(
              "spring.ai.google.genai",
              Bindable.of(GeminiProperties.class),
              new ValidationBindHandler(validator));
    };
  }
}
