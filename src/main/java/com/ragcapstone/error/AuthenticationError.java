package com.ragcapstone.error;

import org.springframework.http.HttpStatus;

/** The caller did not present a valid credential. */
public class AuthenticationError extends AppError {

  public AuthenticationError(String message) {
    super(message);
  }

  @Override
  public HttpStatus status() {
    return HttpStatus.UNAUTHORIZED;
  }

  @Override
  public String code() {
    return "AUTHENTICATION_REQUIRED";
  }
}
