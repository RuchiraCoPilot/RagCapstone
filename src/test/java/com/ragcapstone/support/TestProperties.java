package com.ragcapstone.support;

import com.ragcapstone.config.ChunkingProperties;
import com.ragcapstone.config.IngestionProperties;
import com.ragcapstone.config.ScreeningProperties;
import java.time.Duration;
import java.util.List;

/** Property records for tests; the values mirror the documented defaults. */
public final class TestProperties {

  private TestProperties() {}

  public static ChunkingProperties chunking(int size, int overlap) {
    return new ChunkingProperties(size, overlap);
  }

  public static ChunkingProperties chunkingDefaults() {
    return chunking(512, 50);
  }

  public static IngestionProperties ingestionDefaults() {
    return new IngestionProperties(
        2_000_000,
        Duration.ofSeconds(60),
        new IngestionProperties.Access("local", "internal", List.of("reader")));
  }

  public static ScreeningProperties screeningDefaults() {
    return new ScreeningProperties(50, 0.05);
  }
}
