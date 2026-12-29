package com.ragcapstone.ingest;

/** What an upload ended as, recorded in its audit row. */
public enum IngestionDecision {
  STORED,
  PARTIALLY_QUARANTINED,
  QUARANTINED,
  REJECTED,
  FAILED
}
