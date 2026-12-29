package com.ragcapstone.ingestion.loading;

/**
 * A document that could not be loaded. The message is fixed text and never contains document
 * content; the hash and media type are set when they were known by the time of the failure.
 */
public abstract class DocumentLoadException extends RuntimeException {

  private final String sha256;
  private final String mediaType;

  protected DocumentLoadException(
      String message, String sha256, String mediaType, Throwable cause) {
    super(message, cause);
    this.sha256 = sha256;
    this.mediaType = mediaType;
  }

  public String sha256() {
    return sha256;
  }

  public String mediaType() {
    return mediaType;
  }
}
