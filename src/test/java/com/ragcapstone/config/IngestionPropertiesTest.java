package com.ragcapstone.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class IngestionPropertiesTest {

  private static final String[] DEFAULTS = {
    "rag.chunking.chunk-size-tokens=512",
    "rag.chunking.overlap-tokens=50",
    "rag.ingestion.max-extracted-characters=2000000",
    "rag.ingestion.parse-timeout=60s",
    "rag.ingestion.access.tenant-id=local",
    "rag.ingestion.access.sensitivity-label=internal",
    "rag.ingestion.access.allowed-roles[0]=reader",
    "rag.screening.boundary-window-tokens=50",
    "rag.screening.density-threshold=0.05"
  };

  private ApplicationContextRunner runner(String... overrides) {
    String[] all = new String[DEFAULTS.length + overrides.length];
    System.arraycopy(DEFAULTS, 0, all, 0, DEFAULTS.length);
    System.arraycopy(overrides, 0, all, DEFAULTS.length, overrides.length);
    return new ApplicationContextRunner()
        .withUserConfiguration(IngestionConfig.class)
        .withPropertyValues(all);
  }

  private static Throwable root(Throwable t) {
    Throwable r = t;
    while (r.getCause() != null) {
      r = r.getCause();
    }
    return r;
  }

  @Test
  void defaultsBindFromPropertyValues() {
    runner()
        .run(ctx -> {
          assertThat(ctx).hasNotFailed();
          ChunkingProperties c = ctx.getBean(ChunkingProperties.class);
          assertThat(c.chunkSizeTokens()).isEqualTo(512);
          assertThat(c.overlapTokens()).isEqualTo(50);
          IngestionProperties i = ctx.getBean(IngestionProperties.class);
          assertThat(i.maxExtractedCharacters()).isEqualTo(2_000_000);
          assertThat(i.parseTimeout()).isEqualTo(Duration.ofSeconds(60));
          assertThat(i.access().tenantId()).isEqualTo("local");
          assertThat(i.access().sensitivityLabel()).isEqualTo("internal");
          assertThat(i.access().allowedRoles()).isEqualTo(List.of("reader"));
          ScreeningProperties s = ctx.getBean(ScreeningProperties.class);
          assertThat(s.boundaryWindowTokens()).isEqualTo(50);
          assertThat(s.densityThreshold()).isEqualTo(0.05);
        });
  }

  @Test
  void overlapNotBelowChunkSizeFailsStartupNamingBothProperties() {
    runner("rag.chunking.chunk-size-tokens=100", "rag.chunking.overlap-tokens=100")
        .run(ctx -> {
          assertThat(ctx).hasFailed();
          String message = root(ctx.getStartupFailure()).getMessage();
          assertThat(message)
              .contains("rag.chunking.overlap-tokens")
              .contains("rag.chunking.chunk-size-tokens");
        });
  }

  @Test
  void invalidValuesFailStartup() {
    String[] bad = {
      "rag.chunking.chunk-size-tokens=0",
      "rag.ingestion.max-extracted-characters=0",
      "rag.ingestion.parse-timeout=0s",
      "rag.ingestion.access.allowed-roles[0]=",
      "rag.ingestion.access.tenant-id=",
      "rag.screening.density-threshold=1.5",
      "rag.screening.boundary-window-tokens=0"
    };
    for (String value : bad) {
      runner(value).run(ctx -> assertThat(ctx).as(value).hasFailed());
    }
  }

  @Test
  void emptyAllowedRolesFailStartup() {
    new ApplicationContextRunner()
        .withUserConfiguration(IngestionConfig.class)
        .withPropertyValues(
            "rag.chunking.chunk-size-tokens=512",
            "rag.chunking.overlap-tokens=50",
            "rag.ingestion.max-extracted-characters=10",
            "rag.ingestion.parse-timeout=60s",
            "rag.ingestion.access.tenant-id=local",
            "rag.ingestion.access.sensitivity-label=internal",
            "rag.screening.boundary-window-tokens=50",
            "rag.screening.density-threshold=0.05")
        .run(ctx -> assertThat(ctx).hasFailed());
  }
}
