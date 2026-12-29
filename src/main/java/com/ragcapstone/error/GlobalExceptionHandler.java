package com.ragcapstone.error;

import com.ragcapstone.error.ErrorResponse.ErrorBody;
import com.ragcapstone.error.ErrorResponse.FieldIssue;
import com.ragcapstone.error.ErrorResponse.Meta;
import com.ragcapstone.web.RequestIdFilter;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** Turns every failure into the org error envelope. Stack traces go to the log only. */
@RestControllerAdvice
@ConditionalOnWebApplication
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

  private static final Logger LOG = LoggerFactory.getLogger(GlobalExceptionHandler.class);

  private static final String MULTIPART_MESSAGE =
      "Send exactly one file in a multipart part named 'file'.";
  private static final List<FieldIssue> MULTIPART_DETAILS =
      List.of(new FieldIssue("file", "A single file part named 'file' is required."));

  @Override
  protected ResponseEntity<Object> handleExceptionInternal(
      Exception ex,
      Object body,
      HttpHeaders headers,
      HttpStatusCode statusCode,
      WebRequest request) {
    String code;
    String message;
    if (ex instanceof HttpMessageNotReadableException) {
      code = "MALFORMED_REQUEST";
      message = "The request body is missing or malformed.";
    } else if (statusCode.isSameCodeAs(HttpStatus.NOT_FOUND)) {
      code = "NOT_FOUND";
      message = "The requested resource was not found.";
    } else if (statusCode.isSameCodeAs(HttpStatus.METHOD_NOT_ALLOWED)) {
      code = "METHOD_NOT_ALLOWED";
      message = "The HTTP method is not allowed for this resource.";
    } else {
      HttpStatus status = HttpStatus.resolve(statusCode.value());
      code = status != null ? status.name() : "ERROR";
      message = "The request could not be processed.";
    }
    log(statusCode, ex);
    return respond(statusCode, headers, code, message, null);
  }

  @Override
  protected ResponseEntity<Object> handleMethodArgumentNotValid(
      MethodArgumentNotValidException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    List<FieldIssue> details =
        ex.getBindingResult().getFieldErrors().stream()
            .map(e -> new FieldIssue(e.getField(), e.getDefaultMessage()))
            .toList();
    log(status, ex);
    return respond(status, headers, "VALIDATION_ERROR", "The request is not valid.", details);
  }

  @Override
  protected ResponseEntity<Object> handleMaxUploadSizeExceededException(
      MaxUploadSizeExceededException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    log(status, ex);
    return respond(
        HttpStatus.PAYLOAD_TOO_LARGE,
        headers,
        "FILE_TOO_LARGE",
        "The uploaded file is larger than the limit.",
        null);
  }

  @Override
  protected ResponseEntity<Object> handleHttpMediaTypeNotSupported(
      HttpMediaTypeNotSupportedException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    log(status, ex);
    return respond(
        status,
        headers,
        "UNSUPPORTED_MEDIA_TYPE",
        "The request must be multipart/form-data.",
        null);
  }

  @Override
  protected ResponseEntity<Object> handleMissingServletRequestPart(
      MissingServletRequestPartException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    log(status, ex);
    return respond(status, headers, "VALIDATION_ERROR", MULTIPART_MESSAGE, MULTIPART_DETAILS);
  }

  @ExceptionHandler(MultipartException.class)
  public ResponseEntity<Object> handleMultipart(MultipartException ex) {
    log(HttpStatus.BAD_REQUEST, ex);
    return respond(
        HttpStatus.BAD_REQUEST,
        new HttpHeaders(),
        "VALIDATION_ERROR",
        MULTIPART_MESSAGE,
        MULTIPART_DETAILS);
  }

  @ExceptionHandler(AppError.class)
  public ResponseEntity<Object> handleAppError(AppError ex) {
    log(ex.status(), ex);
    HttpHeaders headers = new HttpHeaders();
    if (ex instanceof RateLimitedError limited) {
      headers.set(HttpHeaders.RETRY_AFTER, Long.toString(limited.retryAfterSeconds()));
    }
    List<FieldIssue> details = ex.details().isEmpty() ? null : ex.details();
    return respond(ex.status(), headers, ex.code(), ex.getMessage(), details);
  }

  @ExceptionHandler(Exception.class)
  public ResponseEntity<Object> handleUnexpected(Exception ex) {
    log(HttpStatus.INTERNAL_SERVER_ERROR, ex);
    return respond(
        HttpStatus.INTERNAL_SERVER_ERROR,
        new HttpHeaders(),
        "INTERNAL_ERROR",
        "An unexpected error occurred.",
        null);
  }

  private static ResponseEntity<Object> respond(
      HttpStatusCode status,
      HttpHeaders headers,
      String code,
      String message,
      List<FieldIssue> details) {
    ErrorResponse body =
        new ErrorResponse(
            new ErrorBody(code, message, details), new Meta(MDC.get(RequestIdFilter.MDC_KEY)));
    return ResponseEntity.status(status).headers(headers).body(body);
  }

  private static void log(HttpStatusCode status, Exception ex) {
    if (status.is5xxServerError()) {
      // The class name only: the message and stack trace can carry document text.
      LOG.error(
          "Request failed with {} exception={}", status.value(), ex.getClass().getSimpleName());
    } else {
      LOG.warn("Request rejected with {}: {}", status.value(), ex.getClass().getSimpleName());
    }
  }
}
