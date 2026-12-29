package com.ragcapstone.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.ragcapstone.Application;
import com.ragcapstone.support.AppModeIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.diagnostics.FailureAnalysis;

class MissingApiKeyFailureAnalyzerTest {

  private static FailureAnalysis analyzeStartupWithKey(String keyValue) {
    Throwable failure =
        catchThrowable(() ->
            new SpringApplicationBuilder(Application.class)
                .web(WebApplicationType.NONE)
                .run(
                    "--spring.ai.google.genai.api-key=test-key",
                    "--spring.ai.google.genai.embedding.api-key=test-key",
                    "--rag.ingest.api-key=" + keyValue,
                    "--spring.datasource.url=jdbc:postgresql://127.0.0.1:1/rag",
                    "--spring.datasource.username=u",
                    "--spring.datasource.password=p",
                    "--spring.main.banner-mode=off"));
    assertThat(failure).as("startup must fail").isNotNull();
    return new MissingApiKeyFailureAnalyzer().analyze(failure);
  }

  private static void assertReportedByName(FailureAnalysis analysis, String value) {
    assertThat(analysis).isNotNull();
    assertThat(analysis.getDescription())
        .isEqualTo("RAG_API_KEY environment variable is not set or is shorter than 32 characters.");
    assertThat(analysis.getAction()).isEqualTo("Set RAG_API_KEY before starting the application.");
    if (!value.isEmpty()) {
      assertThat(analysis.getDescription()).doesNotContain(value);
      assertThat(analysis.getAction()).doesNotContain(value);
    }
  }

  @Test
  void blankKeyIsReportedByName() {
    assertReportedByName(analyzeStartupWithKey(""), "");
  }

  @Test
  void shortKeyIsReportedByName() {
    String shortKey = "s".repeat(31);
    assertReportedByName(analyzeStartupWithKey(shortKey), shortKey);
  }

  @Test
  void testKeyIsLongEnough() {
    assertThat(AppModeIntegrationTest.TEST_API_KEY).hasSizeGreaterThanOrEqualTo(32);
  }
}
