package com.ragcapstone.config;

import org.springframework.ai.model.google.genai.autoconfigure.embedding.GoogleGenAiEmbeddingConnectionAutoConfiguration;
import org.springframework.ai.model.google.genai.autoconfigure.embedding.GoogleGenAiTextEmbeddingAutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Profile;

/**
 * Switches the Gemini embedding model on in the MCP server, only when {@code GEMINI_API_KEY} is
 * set. Spring AI refuses a blank key at startup, and a missing key must never stop the server.
 */
@Configuration(proxyBeanMethods = false)
@Profile("mcp")
@ConditionalOnExpression("!'${GEMINI_API_KEY:}'.isBlank()")
@Import({
  GoogleGenAiEmbeddingConnectionAutoConfiguration.class,
  GoogleGenAiTextEmbeddingAutoConfiguration.class
})
public class McpEmbeddingConfig {}
