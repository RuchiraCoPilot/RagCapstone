package com.ragcapstone.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Limits for reading a document and the access tags every chunk carries. */
@Validated
@ConfigurationProperties(prefix = "rag.ingestion")
public record IngestionProperties(
    @Positive int maxExtractedCharacters,
    @NotNull Duration parseTimeout,
    @Valid @NotNull Access access) {

  /** Fixed access tags copied onto every chunk (RAG-04). */
  public record Access(
      @NotBlank String tenantId,
      @NotBlank String sensitivityLabel,
      @NotEmpty List<@NotBlank String> allowedRoles) {}

  @AssertTrue(message = "rag.ingestion.parse-timeout must be positive")
  boolean isParseTimeoutPositive() {
    return parseTimeout == null || (!parseTimeout.isZero() && !parseTimeout.isNegative());
  }
}
