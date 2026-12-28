package com.ragcapstone.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Binds the same key Spring AI reads, so a blank key fails validation at startup. */
@ConfigurationProperties(prefix = "spring.ai.google.genai")
@Validated
public record GeminiProperties(@NotBlank String apiKey) {}
