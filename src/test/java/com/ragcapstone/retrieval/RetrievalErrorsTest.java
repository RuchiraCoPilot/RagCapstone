package com.ragcapstone.retrieval;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class RetrievalErrorsTest {

  @Test
  void errorsCarryCodeStatusAndFixedMessage() {
    QueryTooLongError tooLong = new QueryTooLongError(512);
    assertThat(tooLong.code()).isEqualTo("QUERY_TOO_LONG");
    assertThat(tooLong.status()).isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(tooLong.getMessage()).isEqualTo("The question is longer than 512 tokens.");

    QueryRejectedError rejected =
        new QueryRejectedError(List.of("ROLE_PLAY", "INSTRUCTION_OVERRIDE", "ROLE_PLAY"));
    assertThat(rejected.code()).isEqualTo("QUERY_REJECTED");
    assertThat(rejected.status()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
    assertThat(rejected.categories()).containsExactly("INSTRUCTION_OVERRIDE", "ROLE_PLAY");
    assertThat(rejected.getMessage())
        .isEqualTo("The question matches injection patterns: INSTRUCTION_OVERRIDE, ROLE_PLAY.");

    EmbeddingNotConfiguredError notConfigured = new EmbeddingNotConfiguredError();
    assertThat(notConfigured.code()).isEqualTo("EMBEDDING_NOT_CONFIGURED");
    assertThat(notConfigured.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    assertThat(notConfigured.getMessage())
        .isEqualTo("GEMINI_API_KEY is not set for the MCP server.");

    DatabaseUnavailableError db = new DatabaseUnavailableError();
    assertThat(db.code()).isEqualTo("DATABASE_UNAVAILABLE");
    assertThat(db.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    assertThat(db.getMessage()).isEqualTo("The database is not reachable.");
  }
}
