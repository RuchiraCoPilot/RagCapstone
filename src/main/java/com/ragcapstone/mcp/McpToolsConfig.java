package com.ragcapstone.mcp;

import com.ragcapstone.config.RetrievalProperties;
import org.springframework.ai.tool.ToolCallback;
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
      RetrievalProperties retrievalProperties,
      PgvectorStatusTool pgvectorStatusTool,
      EmbeddingModelInfoTool embeddingModelInfoTool,
      InspectChunksTool inspectChunksTool,
      IngestionSmokeTestTool ingestionSmokeTestTool,
      QueryVectorsTool queryVectorsTool) {
    ToolCallbackProvider methodTools =
        MethodToolCallbackProvider.builder()
            .toolObjects(
                pgvectorStatusTool,
                embeddingModelInfoTool,
                inspectChunksTool,
                ingestionSmokeTestTool,
                queryVectorsTool)
            .build();
    ToolCallback[] callbacks =
        java.util.Arrays.stream(methodTools.getToolCallbacks())
            .map(c -> typed(c, retrievalProperties))
            .toArray(ToolCallback[]::new);
    return ToolCallbackProvider.from(callbacks);
  }

  private static ToolCallback typed(ToolCallback callback, RetrievalProperties props) {
    return "query_vectors".equals(callback.getToolDefinition().name())
        ? new TypedSchemaToolCallback(callback, props.maxTopK())
        : callback;
  }
}
