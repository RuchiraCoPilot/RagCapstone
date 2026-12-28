package com.ragcapstone;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragcapstone.error.NotFoundError;
import com.ragcapstone.support.AppModeIntegrationTest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@Import(BaseWiringTest.EchoController.class)
class BaseWiringTest extends AppModeIntegrationTest {

  record Echo(@NotBlank String name) {}

  @RestController
  static class EchoController {
    @PostMapping("/test/echo")
    Echo echo(@Valid @RequestBody Echo body) {
      return body;
    }

    @PostMapping("/test/boom")
    void boom() {
      throw new IllegalStateException("secret-internal-detail");
    }

    @PostMapping("/test/not-found")
    void notFound() {
      throw new NotFoundError("no such thing");
    }
  }

  private static final ObjectMapper JSON = new ObjectMapper();

  private ResponseEntity<String> post(String path, String json) {
    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.APPLICATION_JSON);
    return rest.exchange(path, HttpMethod.POST, new HttpEntity<>(json, headers), String.class);
  }

  private static JsonNode tree(ResponseEntity<String> response) throws Exception {
    return JSON.readTree(response.getBody());
  }

  @Test
  void unknownRouteReturnsEnvelopeWithRequestId() throws Exception {
    ResponseEntity<String> r = rest.getForEntity("/no-such-route", String.class);
    assertThat(r.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    String requestId = r.getHeaders().getFirst("X-Request-Id");
    assertThat(requestId).isNotBlank();
    JsonNode body = tree(r);
    assertThat(body.at("/error/code").asText()).isEqualTo("NOT_FOUND");
    assertThat(body.at("/meta/requestId").asText()).isEqualTo(requestId);
    assertThat(r.getHeaders().containsKey("Server")).isFalse();
    assertThat(r.getBody()).doesNotContain("trace", "stackTrace", "exception");
  }

  @Test
  void wrongMethodReturns405Envelope() throws Exception {
    ResponseEntity<String> r = rest.getForEntity("/test/echo", String.class);
    assertThat(r.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
    assertThat(tree(r).at("/error/code").asText()).isEqualTo("METHOD_NOT_ALLOWED");
  }

  @Test
  void malformedJsonReturns400Envelope() throws Exception {
    ResponseEntity<String> r = post("/test/echo", "{\"name\":");
    assertThat(r.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(tree(r).at("/error/code").asText()).isEqualTo("MALFORMED_REQUEST");
  }

  @Test
  void unknownJsonPropertyReturns400() throws Exception {
    ResponseEntity<String> r = post("/test/echo", "{\"name\":\"x\",\"extra\":1}");
    assertThat(r.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(tree(r).at("/error/code").asText()).isEqualTo("MALFORMED_REQUEST");
  }

  @Test
  void invalidBodyReturnsFieldDetails() throws Exception {
    ResponseEntity<String> r = post("/test/echo", "{\"name\":\"\"}");
    assertThat(r.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    JsonNode body = tree(r);
    assertThat(body.at("/error/code").asText()).isEqualTo("VALIDATION_ERROR");
    assertThat(body.at("/error/details/0/field").asText()).isEqualTo("name");
  }

  @Test
  void appErrorUsesItsStatusAndCode() throws Exception {
    ResponseEntity<String> r = post("/test/not-found", "{}");
    assertThat(r.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    JsonNode body = tree(r);
    assertThat(body.at("/error/code").asText()).isEqualTo("NOT_FOUND");
    assertThat(body.at("/error/message").asText()).isEqualTo("no such thing");
  }

  @Test
  void unexpectedErrorReturns500WithoutDetail() throws Exception {
    ResponseEntity<String> r = post("/test/boom", "{}");
    assertThat(r.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
    JsonNode body = tree(r);
    assertThat(body.at("/error/code").asText()).isEqualTo("INTERNAL_ERROR");
    assertThat(body.at("/error/message").asText()).isEqualTo("An unexpected error occurred.");
    assertThat(r.getBody()).doesNotContain("secret-internal-detail");
  }

  @Test
  void otherActuatorEndpointsAreNotExposed() throws Exception {
    for (String path : new String[] {"/actuator/env", "/actuator/beans"}) {
      ResponseEntity<String> r = rest.getForEntity(path, String.class);
      assertThat(r.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
      assertThat(tree(r).at("/error/code").asText()).isEqualTo("NOT_FOUND");
    }
  }
}
