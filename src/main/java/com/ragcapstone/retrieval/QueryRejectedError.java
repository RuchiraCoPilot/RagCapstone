package com.ragcapstone.retrieval;

import com.ragcapstone.error.AppError;
import java.util.List;
import org.springframework.http.HttpStatus;

/** The question matches an injection signature (RAG-20). */
public class QueryRejectedError extends AppError {

  private final List<String> categories;

  public QueryRejectedError(List<String> categories) {
    super(messageFor(sorted(categories)));
    this.categories = sorted(categories);
  }

  private static List<String> sorted(List<String> categories) {
    return categories.stream().distinct().sorted().toList();
  }

  private static String messageFor(List<String> sorted) {
    return "The question matches injection patterns: " + String.join(", ", sorted) + ".";
  }

  public List<String> categories() {
    return categories;
  }

  @Override
  public HttpStatus status() {
    return HttpStatus.UNPROCESSABLE_ENTITY;
  }

  @Override
  public String code() {
    return "QUERY_REJECTED";
  }
}
