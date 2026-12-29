package com.ragcapstone.error;

import com.ragcapstone.error.ErrorResponse.FieldIssue;
import java.util.List;
import org.springframework.http.HttpStatus;

/** An error the API reports to clients with its own status and code. */
public abstract class AppError extends RuntimeException {

  protected AppError(String message) {
    super(message);
  }

  public abstract HttpStatus status();

  public abstract String code();

  /** Per-field detail for the client; empty when there is none. */
  public List<FieldIssue> details() {
    return List.of();
  }
}
