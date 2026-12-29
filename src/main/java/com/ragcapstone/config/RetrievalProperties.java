package com.ragcapstone.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Defaults and limits for retrieving chunks, and the access filter this single-user app uses. */
@Validated
@ConfigurationProperties(prefix = "rag.retrieval")
public record RetrievalProperties(
    @Min(1) int topK,
    @Min(1) int maxTopK,
    @DecimalMin("0.0") @DecimalMax("1.0") double similarityThreshold,
    @Positive int maxQueryTokens,
    @Valid @NotNull Access access) {

  /** The tenant, sensitivity labels and roles every search is limited to (RAG-14). */
  public record Access(
      @NotBlank String tenantId,
      @NotEmpty List<@NotBlank String> sensitivityLabels,
      @NotEmpty List<@NotBlank String> roles) {}

  @AssertTrue(message = "rag.retrieval.top-k must not exceed rag.retrieval.max-top-k")
  boolean isTopKWithinMax() {
    return topK <= maxTopK;
  }
}
