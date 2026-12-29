package com.ragcapstone.ingestion.loading;

/** The document holds more text than the configured limit. */
public class DocumentTooLargeException extends DocumentLoadException {

  public DocumentTooLargeException(String sha256, String mediaType) {
    super("Document text exceeds the limit", sha256, mediaType, null);
  }
}
