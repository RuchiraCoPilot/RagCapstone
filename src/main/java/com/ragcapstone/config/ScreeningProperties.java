package com.ragcapstone.config;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Chunk-boundary window and injection-phrase density threshold. */
@Validated
@ConfigurationProperties(prefix = "rag.screening")
public record ScreeningProperties(
    @Positive int boundaryWindowTokens,
    @DecimalMin("0.0") @DecimalMax("1.0") double densityThreshold) {}
