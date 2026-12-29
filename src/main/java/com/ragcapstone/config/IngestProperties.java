package com.ragcapstone.config;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Upload endpoint settings: the API key, limits and the transaction timeout. */
@Validated
@ConfigurationProperties(prefix = "rag.ingest")
public record IngestProperties(
    @NotBlank @Size(min = 32) String apiKey,
    @NotBlank String connectorId,
    @Positive int rateLimitPerMinute,
    @Positive int rateLimitMaxIdentities,
    @Positive int maxDocuments,
    @NotNull Duration transactionTimeout) {

  @AssertTrue(message = "rag.ingest.transaction-timeout must be positive")
  boolean isTransactionTimeoutPositive() {
    return transactionTimeout == null
        || (!transactionTimeout.isZero() && !transactionTimeout.isNegative());
  }
}
