package com.ragcapstone.config;

import org.springframework.boot.diagnostics.AbstractFailureAnalyzer;
import org.springframework.boot.diagnostics.FailureAnalysis;

/** Reports a missing required environment variable by name. */
public class MissingEnvironmentVariableFailureAnalyzer
    extends AbstractFailureAnalyzer<MissingEnvironmentVariableException> {

  @Override
  protected FailureAnalysis analyze(
      Throwable rootFailure, MissingEnvironmentVariableException cause) {
    return new FailureAnalysis(
        cause.variable() + " environment variable is not set.",
        "Set " + cause.variable() + " before starting the application.",
        cause);
  }
}
