package com.ragcapstone.ingestion;

import java.util.List;

/** The document-level screening decision and the signature library version that made it. */
public record DocumentScreening(
    boolean flagged, List<DocumentFlag> flags, String signatureVersion) {

  public DocumentScreening {
    flags = List.copyOf(flags);
  }
}
