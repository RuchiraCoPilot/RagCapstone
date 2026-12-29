package com.ragcapstone.support;

import com.ragcapstone.config.IngestionConfig;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/** An application context with only the ingestion feature and the real {@code application.yml}. */
public final class IngestionTestContext {

  private IngestionTestContext() {}

  public static ApplicationContextRunner runner(String... propertyValues) {
    return new ApplicationContextRunner()
        .withInitializer(new ConfigDataApplicationContextInitializer())
        .withUserConfiguration(TestConfig.class)
        .withPropertyValues(propertyValues);
  }

  @Configuration
  @Import(IngestionConfig.class)
  @ComponentScan("com.ragcapstone.ingestion")
  static class TestConfig {}
}
