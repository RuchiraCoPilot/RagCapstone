package com.ragcapstone.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** How chunks are sent to the embedding model: batch size and the retry schedule. */
@Validated
@ConfigurationProperties(prefix = "rag.embedding")
public record EmbeddingProperties(@Min(1) @Max(100) int batchSize, @Valid @NotNull Retry retry) {

  /** Retries after the first attempt; the delay grows by {@code multiplier} up to a cap. */
  public record Retry(
      @PositiveOrZero int maxRetries,
      @NotNull Duration initialBackoff,
      @DecimalMin("1.0") double multiplier,
      @NotNull Duration maxBackoff) {}
}
