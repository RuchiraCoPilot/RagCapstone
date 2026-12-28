package com.ragcapstone.error;

import java.util.List;

/** The error envelope every failed request returns. */
public record ErrorResponse(ErrorBody error, Meta meta) {

  public record ErrorBody(String code, String message, List<FieldIssue> details) {}

  public record FieldIssue(String field, String issue) {}

  public record Meta(String requestId) {}
}
