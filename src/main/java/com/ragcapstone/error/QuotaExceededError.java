package com.ragcapstone.error;

import java.util.List;

/** No more new documents can be stored. */
public class QuotaExceededError extends UnprocessableDocumentError {

  public QuotaExceededError(String message) {
    super("STORAGE_QUOTA_EXCEEDED", message, List.of());
  }
}
