package com.ragcapstone.mcp;

import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration(proxyBeanMethods = false)
@Profile("mcp")
public class McpToolsConfig {

  @Bean
  ToolCallbackProvider ragDebugTools(
      PgvectorStatusTool pgvectorStatusTool,
      EmbeddingModelInfoTool embeddingModelInfoTool,
      InspectChunksTool inspectChunksTool,
      IngestionSmokeTestTool ingestionSmokeTestTool) {
    return MethodToolCallbackProvider.builder()
        .toolObjects(
            pgvectorStatusTool, embeddingModelInfoTool, inspectChunksTool, ingestionSmokeTestTool)
        .build();
  }
}
