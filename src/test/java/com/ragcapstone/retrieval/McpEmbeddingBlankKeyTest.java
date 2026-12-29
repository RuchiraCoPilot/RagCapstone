package com.ragcapstone.retrieval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragcapstone.mcp.PgvectorStatusTool;
import com.ragcapstone.support.McpModeIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(
    properties = {
      "spring.ai.google.genai.embedding.api-key=",
      "spring.ai.google.genai.api-key=",
      "GEMINI_API_KEY="
    })
class McpEmbeddingBlankKeyTest extends McpModeIntegrationTest {

  @Autowired QueryEmbeddingService embedding;
  @Autowired PgvectorStatusTool pgvectorStatusTool;

  @Test
  void serverStartsWithABlankKeyAndReportsNotConfigured() {
    assertThatThrownBy(() -> embedding.embed("x")).isInstanceOf(EmbeddingNotConfiguredError.class);
    assertThat(pgvectorStatusTool.checkPgvector().databaseReachable()).isTrue();
  }
}
