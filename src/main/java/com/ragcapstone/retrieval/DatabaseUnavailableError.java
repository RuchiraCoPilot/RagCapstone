package com.ragcapstone.retrieval;

import com.ragcapstone.error.AppError;
import org.springframework.http.HttpStatus;

/** The database could not be reached. */
public class DatabaseUnavailableError extends AppError {

  public DatabaseUnavailableError() {
    super("The database is not reachable.");
  }

  @Override
  public HttpStatus status() {
    return HttpStatus.SERVICE_UNAVAILABLE;
  }

  @Override
  public String code() {
    return "DATABASE_UNAVAILABLE";
  }
}
