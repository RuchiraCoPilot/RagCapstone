package com.ragcapstone.mcp;

import com.ragcapstone.config.EmbeddingModelProperties;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** Reports the configured embedding model. Reads configuration only; calls nothing external. */
@Component
@Profile("mcp")
public class EmbeddingModelInfoTool {

  private final EmbeddingModelProperties properties;

  public EmbeddingModelInfoTool(EmbeddingModelProperties properties) {
    this.properties = properties;
  }

  @Tool(
      name = "get_embedding_model_info",
      description =
          "Read-only: returns the embedding provider, model name and vector dimensions from the"
              + " application configuration.")
  public EmbeddingModelInfo getEmbeddingModelInfo() {
    return new EmbeddingModelInfo(
        "Google Gemini via Spring AI", properties.model(), properties.dimensions());
  }
}
