package com.ragcapstone.ingest;

/**
 * The embedding service failed for good. Carries the class name of the last failure and the number
 * of attempts, never its message (it can hold document text) and never the cause.
 */
public class EmbeddingFailedException extends RuntimeException {

  private final String causeClass;
  private final int attempts;

  public EmbeddingFailedException(String causeClass, int attempts) {
    super("Embedding service failed.");
    this.causeClass = causeClass;
    this.attempts = attempts;
  }

  public String causeClass() {
    return causeClass;
  }

  public int attempts() {
    return attempts;
  }
}
