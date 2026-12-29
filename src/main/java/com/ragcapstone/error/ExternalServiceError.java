package com.ragcapstone.error;

import org.springframework.http.HttpStatus;

/** The embedding service kept failing. */
public class ExternalServiceError extends AppError {

  public ExternalServiceError(String message) {
    super(message);
  }

  @Override
  public HttpStatus status() {
    return HttpStatus.BAD_GATEWAY;
  }

  @Override
  public String code() {
    return "EMBEDDING_SERVICE_ERROR";
  }
}
