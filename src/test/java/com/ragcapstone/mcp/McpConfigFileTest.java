package com.ragcapstone.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class McpConfigFileTest {

  @Test
  void mcpJsonDefinesTheStdioServerWithEnvReferencesOnly() throws Exception {
    JsonNode root = new ObjectMapper().readTree(new File(".mcp.json"));
    JsonNode servers = root.get("mcpServers");
    List<String> names = new ArrayList<>();
    servers.fieldNames().forEachRemaining(names::add);
    assertThat(names).containsExactly("rag-debug");

    JsonNode server = servers.get("rag-debug");
    assertThat(server.get("command").asText()).isEqualTo("java");
    List<String> args = new ArrayList<>();
    server.get("args").forEach(a -> args.add(a.asText()));
    assertThat(args)
        .containsExactly("-jar", "target/ragcapstone.jar", "--spring.profiles.active=mcp");

    JsonNode env = server.get("env");
    List<String> keys = new ArrayList<>();
    env.fieldNames().forEachRemaining(keys::add);
    assertThat(keys).containsExactlyInAnyOrder("DB_URL", "MCP_DB_USERNAME", "MCP_DB_PASSWORD");
    env.forEach(v -> assertThat(v.asText()).matches("^\\$\\{[A-Z_]+\\}$"));
  }
}
