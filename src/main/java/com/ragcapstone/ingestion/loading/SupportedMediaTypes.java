package com.ragcapstone.ingestion.loading;

import java.util.Set;

/** The media types the loader accepts, always detected from content and never from a file name. */
public final class SupportedMediaTypes {

  public static final String PDF = "application/pdf";
  public static final String DOCX =
      "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
  public static final String PPTX =
      "application/vnd.openxmlformats-officedocument.presentationml.presentation";
  public static final String HTML = "text/html";
  public static final String XHTML = "application/xhtml+xml";

  private static final Set<String> ALL = Set.of(PDF, DOCX, PPTX, HTML, XHTML);

  private SupportedMediaTypes() {}

  public static boolean isSupported(String mediaType) {
    return ALL.contains(mediaType);
  }
}
