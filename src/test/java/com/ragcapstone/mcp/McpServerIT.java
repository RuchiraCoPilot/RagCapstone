package com.ragcapstone.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragcapstone.support.PgvectorTestDatabase;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.client.transport.ServerParameters;
import io.modelcontextprotocol.client.transport.StdioClientTransport;
import io.modelcontextprotocol.json.jackson2.JacksonMcpJsonMapper;
import io.modelcontextprotocol.spec.McpSchema;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

/** Starts the built jar in the mcp profile and talks to it over stdio, as Claude Code does. */
class McpServerIT {

  private static final ObjectMapper JSON = new ObjectMapper();

  @Test
  void listsExactlyTheFiveToolsAndCallsThem() throws Exception {
    assertThat(Files.exists(Path.of("target", "ragcapstone.jar")))
        .as("target/ragcapstone.jar must exist: run through './mvnw verify'")
        .isTrue();
    PgvectorTestDatabase db = PgvectorTestDatabase.shared();
    Flyway.configure()
        .dataSource(
            db.jdbcUrl("rag"), PgvectorTestDatabase.APP_USER, PgvectorTestDatabase.APP_PASSWORD)
        .load()
        .migrate();

    ServerParameters params =
        ServerParameters.builder(Path.of(System.getProperty("java.home"), "bin", "java").toString())
            .args("-jar", "target/ragcapstone.jar", "--spring.profiles.active=mcp")
            .env(
                Map.of(
                    "DB_URL", db.jdbcUrl("rag"),
                    "MCP_DB_USERNAME", PgvectorTestDatabase.READONLY_USER,
                    "MCP_DB_PASSWORD", PgvectorTestDatabase.READONLY_PASSWORD))
            .build();
    McpSyncClient client =
        McpClient.sync(
                new StdioClientTransport(params, new JacksonMcpJsonMapper(new ObjectMapper())))
            .initializationTimeout(Duration.ofSeconds(60))
            .requestTimeout(Duration.ofSeconds(60))
            .build();
    try {
      McpSchema.InitializeResult init = client.initialize();
      assertThat(init.serverInfo().name()).isEqualTo("rag-debug");

      List<String> names = client.listTools().tools().stream().map(McpSchema.Tool::name).toList();
      assertThat(names)
          .containsExactlyInAnyOrder(
              "check_pgvector",
              "get_embedding_model_info",
              "inspect_chunks",
              "run_ingestion_test",
              "query_vectors");

      JsonNode status =
          text(client.callTool(new McpSchema.CallToolRequest("check_pgvector", Map.of())));
      assertThat(status.get("databaseReachable").asBoolean()).isTrue();
      assertThat(status.get("pgvectorInstalled").asBoolean()).isTrue();

      JsonNode model =
          text(
              client.callTool(new McpSchema.CallToolRequest("get_embedding_model_info", Map.of())));
      assertThat(model.get("model").asText()).isEqualTo("gemini-embedding-001");
      assertThat(model.get("dimensions").asInt()).isEqualTo(768);

      JsonNode inspected =
          text(
              client.callTool(
                  new McpSchema.CallToolRequest("inspect_chunks", Map.of("documentId", "x"))));
      assertThat(inspected.get("found").asBoolean()).isFalse();
      assertThat(inspected.get("error").asText()).contains("documentId");

      JsonNode smoke =
          text(client.callTool(new McpSchema.CallToolRequest("run_ingestion_test", Map.of())));
      assertThat(smoke.get("passed").asBoolean()).isFalse();
      assertThat(smoke.get("error").asText()).isEqualTo("RAG_API_KEY is not set");

      JsonNode query =
          text(
              client.callTool(
                  new McpSchema.CallToolRequest("query_vectors", Map.of("text", "hello"))));
      assertThat(query.get("error").get("code").asText()).isEqualTo("EMBEDDING_NOT_CONFIGURED");
      assertThat(query.get("error").get("message").asText())
          .isEqualTo("GEMINI_API_KEY is not set for the MCP server.");
      assertThat(query.get("results")).isEmpty();
    } finally {
      client.closeGracefully();
    }
  }

  private static JsonNode text(McpSchema.CallToolResult result) throws Exception {
    assertThat(result.isError()).isNotEqualTo(Boolean.TRUE);
    McpSchema.TextContent content = (McpSchema.TextContent) result.content().get(0);
    return JSON.readTree(content.text());
  }
}
