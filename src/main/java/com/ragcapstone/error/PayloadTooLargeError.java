package com.ragcapstone.error;

import org.springframework.http.HttpStatus;

/** A file or its extracted text is over a size limit. */
public class PayloadTooLargeError extends AppError {

  private final String code;

  public PayloadTooLargeError(String code, String message) {
    super(message);
    this.code = code;
  }

  @Override
  public HttpStatus status() {
    return HttpStatus.PAYLOAD_TOO_LARGE;
  }

  @Override
  public String code() {
    return code;
  }
}
