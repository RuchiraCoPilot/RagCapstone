package com.ragcapstone.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.metadata.ToolMetadata;

/**
 * Publishes a corrected input schema for query_vectors. The tool takes its two options as {@code
 * JsonNode} so a wrongly typed value reaches it (and is answered as data), but the schema generator
 * then calls them objects. This wrapper tells clients the real types; calls are passed through
 * unchanged.
 */
final class TypedSchemaToolCallback implements ToolCallback {

  private static final ObjectMapper JSON = new ObjectMapper();

  private final ToolCallback delegate;
  private final ToolDefinition definition;

  TypedSchemaToolCallback(ToolCallback delegate, int maxTopK) {
    this.delegate = delegate;
    this.definition = withTypedOptions(delegate.getToolDefinition(), maxTopK);
  }

  private static ToolDefinition withTypedOptions(ToolDefinition original, int maxTopK) {
    try {
      JsonNode schema = JSON.readTree(original.inputSchema());
      ObjectNode properties = (ObjectNode) schema.get("properties");
      retype((ObjectNode) properties.get("topK"), new Bounds("integer", 1, maxTopK));
      retype((ObjectNode) properties.get("similarityThreshold"), new Bounds("number", 0.0, 1.0));
      return ToolDefinition.builder()
          .name(original.name())
          .description(original.description())
          .inputSchema(JSON.writeValueAsString(schema))
          .build();
    } catch (java.io.IOException e) {
      throw new IllegalStateException("The query_vectors schema could not be read.", e);
    }
  }

  private record Bounds(String type, Number minimum, Number maximum) {}

  private static void retype(ObjectNode property, Bounds bounds) {
    property.put("type", bounds.type());
    property.set("minimum", JSON.valueToTree(bounds.minimum()));
    property.set("maximum", JSON.valueToTree(bounds.maximum()));
  }

  @Override
  public ToolDefinition getToolDefinition() {
    return definition;
  }

  @Override
  public ToolMetadata getToolMetadata() {
    return delegate.getToolMetadata();
  }

  @Override
  public String call(String toolInput) {
    return delegate.call(toolInput);
  }

  @Override
  public String call(String toolInput, ToolContext toolContext) {
    return delegate.call(toolInput, toolContext);
  }
}
