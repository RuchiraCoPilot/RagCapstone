package com.ragcapstone.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

class RetrievalYmlTest {

  @Test
  void documentedDefaultsArePresent() throws IOException {
    List<PropertySource<?>> docs =
        new YamlPropertySourceLoader()
            .load("application", new ClassPathResource("application.yml"));
    PropertySource<?> p = docs.get(0);
    assertThat(p.getProperty("rag.retrieval.top-k")).isEqualTo(5);
    assertThat(p.getProperty("rag.retrieval.max-top-k")).isEqualTo(50);
    assertThat(p.getProperty("rag.retrieval.similarity-threshold")).isEqualTo(0.75);
    assertThat(p.getProperty("rag.retrieval.max-query-tokens")).isEqualTo(512);
    assertThat(p.getProperty("rag.retrieval.access.tenant-id")).isEqualTo("local");
    assertThat(p.getProperty("rag.retrieval.access.sensitivity-labels[0]")).isEqualTo("internal");
    assertThat(p.getProperty("rag.retrieval.access.roles[0]")).isEqualTo("reader");
    assertThat(p.getProperty("rag.ingestion.chunk-size-tokens")).isNull();
    assertThat(p.getProperty("rag.chunking.chunk-size-tokens")).isEqualTo(512);
    assertThat(p.getProperty("rag.embedding.batch-size")).isEqualTo(100);
  }

  @Test
  void rootKeyRagAppearsOnlyOnceInTheFirstDocument() throws IOException {
    String raw =
        new String(
            new ClassPathResource("application.yml").getInputStream().readAllBytes(),
            StandardCharsets.UTF_8);
    long topLevelRag = raw.lines().filter(l -> l.equals("rag:")).count();
    assertThat(topLevelRag).isEqualTo(1);
  }
}
