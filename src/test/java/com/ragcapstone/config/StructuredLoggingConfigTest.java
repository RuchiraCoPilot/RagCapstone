package com.ragcapstone.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.logging.LogFile;
import org.springframework.boot.logging.LoggingInitializationContext;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.logging.LoggingSystemProperties;
import org.springframework.core.env.StandardEnvironment;

/**
 * SPRING-07: once logback-spring.xml exists, Spring Boot builds no default configuration, so the
 * file itself must choose the structured (ECS JSON) appenders. Loads the real file per profile.
 */
class StructuredLoggingConfigTest {

  private static final ObjectMapper JSON = new ObjectMapper();
  private static final String SENTINEL = "structured-logging-sentinel";

  @TempDir Path tmp;

  private final PrintStream originalOut = System.out;

  @AfterEach
  void restoreLogging() {
    System.setOut(originalOut);
    LoggingSystem system = LoggingSystem.get(getClass().getClassLoader());
    system.cleanUp();
    system.beforeInitialize();
    StandardEnvironment env = new StandardEnvironment();
    system.initialize(new LoggingInitializationContext(env), null, null);
    System.clearProperty("LOG_FILE");
    System.clearProperty("CONSOLE_LOG_STRUCTURED_FORMAT");
    System.clearProperty("FILE_LOG_STRUCTURED_FORMAT");
  }

  private void initialize(StandardEnvironment env) {
    LogFile logFile = LogFile.get(env);
    new LoggingSystemProperties(env).apply(logFile);
    LoggingSystem system = LoggingSystem.get(getClass().getClassLoader());
    system.cleanUp();
    system.beforeInitialize();
    system.initialize(
        new LoggingInitializationContext(env), "classpath:logback-spring.xml", logFile);
  }

  private static JsonNode onlyLineWith(String output) throws Exception {
    for (String line : output.split("\\R")) {
      if (line.contains(SENTINEL)) {
        return JSON.readTree(line);
      }
    }
    throw new AssertionError("no log line with the sentinel in: " + output);
  }

  @Test
  void appProfileWritesEcsJsonToTheConsole() throws Exception {
    ByteArrayOutputStream captured = new ByteArrayOutputStream();
    System.setOut(new PrintStream(captured, true, StandardCharsets.UTF_8));
    StandardEnvironment env = new StandardEnvironment();
    env.getSystemProperties().put("logging.structured.format.console", "ecs");
    initialize(env);

    Logger log = LoggerFactory.getLogger("structured.config.test");
    log.info(SENTINEL);

    JsonNode json = onlyLineWith(captured.toString(StandardCharsets.UTF_8));
    assertThat(json.has("@timestamp")).isTrue();
    assertThat(json.path("message").asText()).isEqualTo(SENTINEL);
    assertThat(json.has("ecs.version") || json.has("ecs")).isTrue();
  }

  @Test
  void mcpProfileWritesEcsJsonToTheLogFileAndNothingToTheConsole() throws Exception {
    ByteArrayOutputStream captured = new ByteArrayOutputStream();
    System.setOut(new PrintStream(captured, true, StandardCharsets.UTF_8));
    Path file = tmp.resolve("mcp.log");
    StandardEnvironment env = new StandardEnvironment();
    env.setActiveProfiles("mcp");
    env.getSystemProperties().put("logging.file.name", file.toString());
    env.getSystemProperties().put("logging.structured.format.file", "ecs");
    initialize(env);

    Logger log = LoggerFactory.getLogger("structured.config.test");
    log.info(SENTINEL);

    JsonNode json = onlyLineWith(Files.readString(file));
    assertThat(json.has("@timestamp")).isTrue();
    assertThat(json.path("message").asText()).isEqualTo(SENTINEL);
    assertThat(captured.toString(StandardCharsets.UTF_8))
        .as("stdout carries the MCP protocol")
        .doesNotContain(SENTINEL);
  }

  @Test
  void appProfileWritesNoSpringLogFileInTheTempDirectory() throws Exception {
    Path springLog = Path.of(System.getProperty("java.io.tmpdir"), "spring.log");
    long before = Files.exists(springLog) ? Files.size(springLog) : -1;
    System.setOut(new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8));
    StandardEnvironment env = new StandardEnvironment();
    env.getSystemProperties().put("logging.structured.format.console", "ecs");
    initialize(env);

    LoggerFactory.getLogger("structured.config.test").info(SENTINEL);

    long after = Files.exists(springLog) ? Files.size(springLog) : -1;
    assertThat(after).isEqualTo(before);
  }
}
