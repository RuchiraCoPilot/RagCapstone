package com.ragcapstone.config;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Chunk size and overlap, in cl100k_base tokens. */
@Validated
@ConfigurationProperties(prefix = "rag.chunking")
public record ChunkingProperties(@Positive int chunkSizeTokens, @PositiveOrZero int overlapTokens) {

  @AssertTrue(
      message = "rag.chunking.overlap-tokens must be smaller than rag.chunking.chunk-size-tokens")
  boolean isOverlapSmallerThanChunkSize() {
    return overlapTokens < chunkSizeTokens;
  }
}
