package com.ragcapstone.ingestion.loading;

import com.ragcapstone.ingestion.screening.HiddenTextFindings;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A parsed document. {@code pages} are raw per-page segments (one segment for a non-PDF). {@code
 * metadata} holds the non-blank values Tika reported, keyed by title, creator, subject,
 * description, keywords and comments.
 */
public record LoadedDocument(
    UUID documentId,
    String documentName,
    String sha256,
    String mediaType,
    boolean isPdf,
    List<String> pages,
    Map<String, String> metadata,
    HiddenTextFindings hiddenText) {

  public Integer pageCount() {
    return isPdf ? pages.size() : null;
  }
}
