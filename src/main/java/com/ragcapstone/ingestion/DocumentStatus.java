package com.ragcapstone.ingestion;

/** What happened to one file in a batch. */
public enum DocumentStatus {
  CHUNKED,
  EMPTY,
  UNSUPPORTED_TYPE,
  UNREADABLE,
  TOO_LARGE
}
