package com.ragcapstone.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import com.ragcapstone.Application;
import com.ragcapstone.support.AppModeIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.diagnostics.FailureAnalysis;

class MissingGeminiKeyFailureAnalyzerTest {

  private static FailureAnalysis analyzeStartupWithKey(String keyValue) {
    Throwable failure =
        catchThrowable(() ->
            new SpringApplicationBuilder(Application.class)
                .web(WebApplicationType.NONE)
                .run(
                    "--spring.ai.google.genai.api-key=" + keyValue,
                    "--spring.ai.google.genai.embedding.api-key=x",
                    "--rag.ingest.api-key=" + AppModeIntegrationTest.TEST_API_KEY,
                    "--spring.datasource.url=jdbc:postgresql://127.0.0.1:1/rag",
                    "--spring.datasource.username=u",
                    "--spring.datasource.password=p",
                    "--spring.main.banner-mode=off"));
    assertThat(failure).as("startup must fail").isNotNull();
    return new MissingGeminiKeyFailureAnalyzer().analyze(failure);
  }

  private static void assertReportedByName(FailureAnalysis analysis) {
    assertThat(analysis).isNotNull();
    assertThat(analysis.getDescription())
        .isEqualTo("GEMINI_API_KEY environment variable is not set.");
    assertThat(analysis.getAction())
        .isEqualTo("Set GEMINI_API_KEY before starting the application.");
  }

  @Test
  void blankKeyIsReportedByName() {
    assertReportedByName(analyzeStartupWithKey(""));
  }

  @Test
  void whitespaceKeyIsReportedByName() {
    assertReportedByName(analyzeStartupWithKey("   "));
  }
}
