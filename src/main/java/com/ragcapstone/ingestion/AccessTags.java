package com.ragcapstone.ingestion;

import java.util.List;

/** Access tags carried by every chunk so the store can filter on them later (RAG-04). */
public record AccessTags(String tenantId, String sensitivityLabel, List<String> allowedRoles) {

  public AccessTags {
    allowedRoles = List.copyOf(allowedRoles);
  }
}
