package com.ragcapstone.error;

import org.springframework.http.HttpStatus;

/** The request or the file is not a type the endpoint takes. */
public class UnsupportedFileTypeError extends AppError {

  private final String code;

  public UnsupportedFileTypeError(String code, String message) {
    super(message);
    this.code = code;
  }

  @Override
  public HttpStatus status() {
    return HttpStatus.UNSUPPORTED_MEDIA_TYPE;
  }

  @Override
  public String code() {
    return code;
  }
}
