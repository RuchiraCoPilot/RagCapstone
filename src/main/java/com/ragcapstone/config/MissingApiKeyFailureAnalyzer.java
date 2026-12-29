package com.ragcapstone.config;

import org.springframework.boot.context.properties.bind.validation.BindValidationException;
import org.springframework.boot.diagnostics.AbstractFailureAnalyzer;
import org.springframework.boot.diagnostics.FailureAnalysis;

/** Reports a missing or short upload API key by variable name. Never includes any value. */
public class MissingApiKeyFailureAnalyzer extends AbstractFailureAnalyzer<BindValidationException> {

  @Override
  protected FailureAnalysis analyze(Throwable rootFailure, BindValidationException cause) {
    if (!"rag.ingest".equals(cause.getValidationErrors().getName().toString())) {
      return null;
    }
    return new FailureAnalysis(
        "RAG_API_KEY environment variable is not set or is shorter than 32 characters.",
        "Set RAG_API_KEY before starting the application.",
        cause);
  }
}
