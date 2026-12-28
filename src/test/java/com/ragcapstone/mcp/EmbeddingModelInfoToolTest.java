package com.ragcapstone.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragcapstone.config.EmbeddingModelProperties;
import com.ragcapstone.config.ModelConfig;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class EmbeddingModelInfoToolTest {

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner()
          .withInitializer(new ConfigDataApplicationContextInitializer())
          .withUserConfiguration(ModelConfig.class);

  @Test
  void returnsConfiguredModelAndDimensions() {
    runner.run(context -> {
      EmbeddingModelInfo info =
          new EmbeddingModelInfoTool(context.getBean(EmbeddingModelProperties.class))
              .getEmbeddingModelInfo();
      assertThat(info)
          .isEqualTo(
              new EmbeddingModelInfo("Google Gemini via Spring AI", "gemini-embedding-001", 768));
    });
  }

  @Test
  void overriddenPropertyChangesTheResult() {
    runner
        .withPropertyValues(
            "spring.ai.google.genai.embedding.text.options.model=other-model",
            "spring.ai.google.genai.embedding.text.options.dimensions=1536")
        .run(context -> {
          EmbeddingModelInfo info =
              new EmbeddingModelInfoTool(context.getBean(EmbeddingModelProperties.class))
                  .getEmbeddingModelInfo();
          assertThat(info)
              .isEqualTo(
                  new EmbeddingModelInfo("Google Gemini via Spring AI", "other-model", 1536));
        });
  }
}
