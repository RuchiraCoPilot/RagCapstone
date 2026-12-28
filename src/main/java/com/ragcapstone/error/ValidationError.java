package com.ragcapstone.error;

import org.springframework.http.HttpStatus;

public class ValidationError extends AppError {

  public ValidationError(String message) {
    super(message);
  }

  @Override
  public HttpStatus status() {
    return HttpStatus.BAD_REQUEST;
  }

  @Override
  public String code() {
    return "VALIDATION_ERROR";
  }
}
