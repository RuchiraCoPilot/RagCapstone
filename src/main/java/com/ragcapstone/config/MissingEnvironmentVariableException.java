package com.ragcapstone.config;

/** A required environment variable is not set. Carries the variable name only, never a value. */
public class MissingEnvironmentVariableException extends RuntimeException {

  private final String variable;

  public MissingEnvironmentVariableException(String variable) {
    super(variable + " environment variable is not set.");
    this.variable = variable;
  }

  public String variable() {
    return variable;
  }
}
