package com.ragcapstone.ingestion.loading;

/** The content is not one of the allowlisted types (or is empty). */
public class UnsupportedDocumentTypeException extends DocumentLoadException {

  public UnsupportedDocumentTypeException(String sha256, String mediaType) {
    super("Unsupported document type", sha256, mediaType, null);
  }
}
