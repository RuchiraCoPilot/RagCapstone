package com.ragcapstone.ingestion;

/** Why a whole document was flagged during screening. */
public enum DocumentFlag {
  INJECTION_PATTERN_IN_TEXT,
  INJECTION_PATTERN_IN_METADATA,
  HIDDEN_TEXT
}
