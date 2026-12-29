package com.ragcapstone.retrieval;

import com.ragcapstone.error.ValidationError;
import java.util.List;
import java.util.Objects;

/** The tenant, sensitivity labels and roles a search is limited to (RAG-14). */
public record AccessFilter(String tenantId, List<String> sensitivityLabels, List<String> roles) {

  /** Rejects a missing, blank or empty part. The message never names a value. */
  public void requireValid() {
    if (isBlank(tenantId) || isInvalid(sensitivityLabels) || isInvalid(roles)) {
      throw new ValidationError("The access filter is required.");
    }
  }

  private static boolean isBlank(String value) {
    return value == null || value.isBlank();
  }

  private static boolean isInvalid(List<String> values) {
    return values == null
        || values.isEmpty()
        || values.stream().anyMatch(v -> Objects.isNull(v) || v.isBlank());
  }
}
