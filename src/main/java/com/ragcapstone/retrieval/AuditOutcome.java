package com.ragcapstone.retrieval;

/** How a retrieval call ended, as written to the audit log. */
public enum AuditOutcome {
  RETURNED,
  EMPTY,
  REJECTED_VALIDATION,
  REJECTED_TOO_LONG,
  REJECTED_INJECTION,
  FAILED_EMBEDDING,
  FAILED_DATABASE,
  FAILED_INTERNAL
}
