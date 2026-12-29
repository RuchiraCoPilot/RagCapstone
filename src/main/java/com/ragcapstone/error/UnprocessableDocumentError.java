package com.ragcapstone.error;

import com.ragcapstone.error.ErrorResponse.FieldIssue;
import java.util.List;
import org.springframework.http.HttpStatus;

/** The request is well formed but the document cannot be taken as it is. */
public class UnprocessableDocumentError extends AppError {

  private final String code;
  private final List<FieldIssue> details;

  public UnprocessableDocumentError(String code, String message, List<FieldIssue> details) {
    super(message);
    this.code = code;
    this.details = List.copyOf(details);
  }

  @Override
  public HttpStatus status() {
    return HttpStatus.UNPROCESSABLE_ENTITY;
  }

  @Override
  public String code() {
    return code;
  }

  @Override
  public List<FieldIssue> details() {
    return details;
  }
}
