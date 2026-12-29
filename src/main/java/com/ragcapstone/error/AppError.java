package com.ragcapstone.error;

import org.springframework.http.HttpStatus;

/** An error the API reports to clients with its own status and code. */
public abstract class AppError extends RuntimeException {

  protected AppError(String message) {
    super(message);
  }

  public abstract HttpStatus status();

  public abstract String code();
}
