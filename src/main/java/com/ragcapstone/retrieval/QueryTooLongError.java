package com.ragcapstone.retrieval;

import com.ragcapstone.error.AppError;
import org.springframework.http.HttpStatus;

/** The question is longer than the token limit (RAG-22). */
public class QueryTooLongError extends AppError {

  public QueryTooLongError(int maxTokens) {
    super("The question is longer than " + maxTokens + " tokens.");
  }

  @Override
  public HttpStatus status() {
    return HttpStatus.BAD_REQUEST;
  }

  @Override
  public String code() {
    return "QUERY_TOO_LONG";
  }
}
