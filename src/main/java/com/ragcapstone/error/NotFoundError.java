package com.ragcapstone.error;

import org.springframework.http.HttpStatus;

public class NotFoundError extends AppError {

  public NotFoundError(String message) {
    super(message);
  }

  @Override
  public HttpStatus status() {
    return HttpStatus.NOT_FOUND;
  }

  @Override
  public String code() {
    return "NOT_FOUND";
  }
}
