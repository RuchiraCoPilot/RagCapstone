package com.ragcapstone.ingestion.loading;

/** Corrupt, encrypted, timed out, refused by a full pool, or not fully screenable. */
public class UnreadableDocumentException extends DocumentLoadException {

  public UnreadableDocumentException(String sha256, String mediaType) {
    this(sha256, mediaType, null);
  }

  public UnreadableDocumentException(String sha256, String mediaType, Throwable cause) {
    super("Document could not be read", sha256, mediaType, cause);
  }
}
