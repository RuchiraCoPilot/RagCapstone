package com.ragcapstone.config;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@ConfigurationProperties("spring.ai.google.genai.embedding.text.options")
@Validated
public record EmbeddingModelProperties(@NotBlank String model, @Positive int dimensions) {}
