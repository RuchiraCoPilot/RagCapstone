package com.ragcapstone.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** How long held-back chunks and audit records are kept (DATA-03). */
@Validated
@ConfigurationProperties(prefix = "rag.retention")
public record RetentionProperties(
    @NotNull Duration quarantinedChunks,
    @NotNull Duration auditRecords,
    @NotBlank String cron,
    @Positive int batchSize) {}
