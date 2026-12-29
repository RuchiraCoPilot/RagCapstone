package com.ragcapstone.error;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragcapstone.error.ErrorResponse.FieldIssue;
import com.ragcapstone.support.AppModeIntegrationTest;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

@ExtendWith(OutputCaptureExtension.class)
@Import(IngestErrorMappingTest.ThrowingController.class)
class IngestErrorMappingTest extends AppModeIntegrationTest {

  private static final List<FieldIssue> ISSUES = List.of(new FieldIssue("file", "BAD"));

  private static final Map<String, Supplier<Exception>> THROWERS =
      Map.ofEntries(
          Map.entry("validation", () -> new ValidationError("bad input")),
          Map.entry("validation-details", () -> new ValidationError("bad input", ISSUES)),
          Map.entry("auth", () -> new AuthenticationError("auth needed")),
          Map.entry("too-large", () -> new PayloadTooLargeError("DOCUMENT_TOO_LARGE", "too big")),
          Map.entry(
              "type", () -> new UnsupportedFileTypeError("UNSUPPORTED_FILE_TYPE", "not supported")),
          Map.entry(
              "unprocessable",
              () -> new UnprocessableDocumentError("EMPTY_DOCUMENT", "no text", List.of())),
          Map.entry("quarantined", () -> new DocumentQuarantinedError(ISSUES)),
          Map.entry("quota", () -> new QuotaExceededError("quota reached")),
          Map.entry("rate", () -> new RateLimitedError(17)),
          Map.entry("external", () -> new ExternalServiceError("embedding failed")),
          Map.entry("max-upload", () -> new MaxUploadSizeExceededException(1024)),
          Map.entry(
              "media-type",
              () -> new HttpMediaTypeNotSupportedException("application/json not supported")),
          Map.entry("missing-part", () -> new MissingServletRequestPartException("file")),
          Map.entry(
              "multipart",
              () ->
                  new org.springframework.web.multipart.MultipartException(
                      "secret-internal-detail")),
          Map.entry(
              "cause",
              () ->
                  new IllegalStateException(
                      "outer", new RuntimeException("secret-internal-detail"))),
          Map.entry("boom", () -> new IllegalStateException("secret-internal-detail")));

  @RestController
  static class ThrowingController {
    @PostMapping("/test/error/{kind}")
    void fail(@PathVariable String kind) throws Exception {
      throw THROWERS.get(kind).get();
    }
  }

  private static final ObjectMapper JSON = new ObjectMapper();

  private ResponseEntity<String> trigger(String kind) {
    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_JSON);
    return rest.exchange(
        "/test/error/" + kind, HttpMethod.POST, new HttpEntity<>("{}", headers), String.class);
  }

  private void expect(String kind, HttpStatus status, String code, boolean withDetails)
      throws Exception {
    ResponseEntity<String> r = trigger(kind);
    assertThat(r.getStatusCode()).as(kind).isEqualTo(status);
    JsonNode body = JSON.readTree(r.getBody());
    assertThat(body.at("/error/code").asText()).as(kind).isEqualTo(code);
    assertThat(body.at("/meta/requestId").asText())
        .isEqualTo(r.getHeaders().getFirst("X-Request-Id"));
    if (withDetails) {
      assertThat(body.at("/error/details/0/field").asText()).isEqualTo("file");
      assertThat(body.at("/error/details/0/issue").asText()).isEqualTo("BAD");
    } else {
      assertThat(body.at("/error/details").isMissingNode() || body.at("/error/details").isNull())
          .as(kind + " details absent")
          .isTrue();
    }
  }

  @Test
  void everyAppErrorUsesItsStatusCodeAndDetails() throws Exception {
    expect("validation", HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", false);
    expect("validation-details", HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", true);
    expect("auth", HttpStatus.UNAUTHORIZED, "AUTHENTICATION_REQUIRED", false);
    expect("too-large", HttpStatus.PAYLOAD_TOO_LARGE, "DOCUMENT_TOO_LARGE", false);
    expect("type", HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_FILE_TYPE", false);
    expect("unprocessable", HttpStatus.UNPROCESSABLE_ENTITY, "EMPTY_DOCUMENT", false);
    expect("quarantined", HttpStatus.UNPROCESSABLE_ENTITY, "DOCUMENT_QUARANTINED", true);
    expect("quota", HttpStatus.UNPROCESSABLE_ENTITY, "STORAGE_QUOTA_EXCEEDED", false);
    expect("rate", HttpStatus.TOO_MANY_REQUESTS, "RATE_LIMITED", false);
    expect("external", HttpStatus.BAD_GATEWAY, "EMBEDDING_SERVICE_ERROR", false);
  }

  @Test
  void rateLimitedSetsRetryAfter() {
    assertThat(trigger("rate").getHeaders().getFirst("Retry-After")).isEqualTo("17");
  }

  @Test
  void multipartFrameworkExceptionsGetTheEnvelope() throws Exception {
    expect("max-upload", HttpStatus.PAYLOAD_TOO_LARGE, "FILE_TOO_LARGE", false);
    expect("media-type", HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_MEDIA_TYPE", false);
    ResponseEntity<String> part = trigger("missing-part");
    assertThat(part.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    JsonNode body = JSON.readTree(part.getBody());
    assertThat(body.at("/error/code").asText()).isEqualTo("VALIDATION_ERROR");
    assertThat(body.at("/error/details/0/field").asText()).isEqualTo("file");
    ResponseEntity<String> multipart = trigger("multipart");
    assertThat(multipart.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(JSON.readTree(multipart.getBody()).at("/error/code").asText())
        .isEqualTo("VALIDATION_ERROR");
  }

  @Test
  void bodiesNeverCarryTheExceptionMessageOrStackTrace() {
    for (String kind : List.of("cause", "boom", "multipart", "max-upload")) {
      String body = trigger(kind).getBody();
      assertThat(body).as(kind).doesNotContain("secret-internal-detail", "at com.", "stackTrace");
    }
  }

  @Test
  void serverErrorsAreLoggedWithTheClassNameOnly(CapturedOutput out) {
    trigger("boom");
    String errorLine =
        out.getAll()
            .lines()
            .filter(l -> l.contains("ERROR") && l.contains("Request failed"))
            .findFirst()
            .orElse("");
    assertThat(errorLine)
        .contains("IllegalStateException")
        .doesNotContain("secret-internal-detail");
    assertThat(out.getAll()).doesNotContain("secret-internal-detail");
    assertThat(out.getAll()).doesNotContain("at org.springframework");
    trigger("validation");
    assertThat(
            out.getAll().lines().anyMatch(l -> l.contains("WARN") && l.contains("ValidationError")))
        .isTrue();
  }
}
