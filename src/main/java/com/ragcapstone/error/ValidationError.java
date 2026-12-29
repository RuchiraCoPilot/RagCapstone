package com.ragcapstone.error;

import com.ragcapstone.error.ErrorResponse.FieldIssue;
import java.util.List;
import org.springframework.http.HttpStatus;

public class ValidationError extends AppError {

  private final List<FieldIssue> details;

  public ValidationError(String message) {
    this(message, List.of());
  }

  public ValidationError(String message, List<FieldIssue> details) {
    super(message);
    this.details = List.copyOf(details);
  }

  @Override
  public HttpStatus status() {
    return HttpStatus.BAD_REQUEST;
  }

  @Override
  public String code() {
    return "VALIDATION_ERROR";
  }

  @Override
  public List<FieldIssue> details() {
    return details;
  }
}
