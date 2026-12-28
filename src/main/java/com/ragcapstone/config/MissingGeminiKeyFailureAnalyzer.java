package com.ragcapstone.config;

import org.springframework.boot.context.properties.bind.validation.BindValidationException;
import org.springframework.boot.diagnostics.AbstractFailureAnalyzer;
import org.springframework.boot.diagnostics.FailureAnalysis;

/** Reports a missing Gemini key by variable name. Never includes any property value. */
public class MissingGeminiKeyFailureAnalyzer
    extends AbstractFailureAnalyzer<BindValidationException> {

  @Override
  protected FailureAnalysis analyze(Throwable rootFailure, BindValidationException cause) {
    if (!"spring.ai.google.genai".equals(cause.getValidationErrors().getName().toString())) {
      return null;
    }
    return new FailureAnalysis(
        "GEMINI_API_KEY environment variable is not set.",
        "Set GEMINI_API_KEY before starting the application.",
        cause);
  }
}
