package com.ragcapstone.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

class IngestionYmlTest {

  @Test
  void applicationYmlCarriesTheDocumentedDefaults() throws IOException {
    List<PropertySource<?>> docs =
        new YamlPropertySourceLoader()
            .load("application", new ClassPathResource("application.yml"));
    PropertySource<?> p = docs.get(0);
    assertThat(p.getProperty("rag.chunking.chunk-size-tokens")).isEqualTo(512);
    assertThat(p.getProperty("rag.chunking.overlap-tokens")).isEqualTo(50);
    assertThat(p.getProperty("rag.ingestion.max-extracted-characters")).isEqualTo(2000000);
    assertThat(p.getProperty("rag.ingestion.parse-timeout")).isEqualTo("60s");
    assertThat(p.getProperty("rag.ingestion.access.tenant-id")).isEqualTo("local");
    assertThat(p.getProperty("rag.ingestion.access.sensitivity-label")).isEqualTo("internal");
    assertThat(p.getProperty("rag.ingestion.access.allowed-roles[0]")).isEqualTo("reader");
    assertThat(p.getProperty("rag.screening.boundary-window-tokens")).isEqualTo(50);
    assertThat(p.getProperty("rag.screening.density-threshold")).isEqualTo(0.05);
  }
}
