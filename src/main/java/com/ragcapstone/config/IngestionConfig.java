package com.ragcapstone.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Registers the typed ingestion settings. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({
  ChunkingProperties.class,
  IngestionProperties.class,
  ScreeningProperties.class
})
public class IngestionConfig {}
