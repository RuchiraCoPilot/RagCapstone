package com.ragcapstone;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragcapstone.support.JarProcess;
import com.ragcapstone.support.PgvectorTestDatabase;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Starts the built jar the way a developer would and checks how it fails. */
class StartupFailureIT {

  private static final String KEY_MESSAGE = "GEMINI_API_KEY environment variable is not set.";
  private static final String KEY_ACTION = "Set GEMINI_API_KEY before starting the application.";

  private static final String VALID_RAG_KEY = "valid-rag-api-key-0123456789-abcdefgh";
  private static final String RAG_MESSAGE =
      "RAG_API_KEY environment variable is not set or is shorter than 32 characters.";
  private static final String RAG_ACTION = "Set RAG_API_KEY before starting the application.";

  private static Map<String, String> baseEnv() {
    Map<String, String> env = new HashMap<>();
    env.put("DB_URL", PgvectorTestDatabase.shared().jdbcUrl("rag"));
    env.put("DB_USERNAME", PgvectorTestDatabase.APP_USER);
    env.put("DB_PASSWORD", PgvectorTestDatabase.APP_PASSWORD);
    env.put("RAG_API_KEY", VALID_RAG_KEY);
    return env;
  }

  @Test
  void absentKeyFailsNamingTheVariable() {
    JarProcess.Result result = JarProcess.run(baseEnv());
    assertThat(result.exitCode()).isNotZero();
    assertThat(result.output()).contains(KEY_MESSAGE).contains(KEY_ACTION);
  }

  @Test
  void absentRagApiKeyNamesTheVariable() {
    Map<String, String> env = baseEnv();
    env.remove("RAG_API_KEY");
    env.put("GEMINI_API_KEY", "fake-gemini-key-value");
    JarProcess.Result result = JarProcess.run(env);
    assertThat(result.exitCode()).isNotZero();
    assertThat(result.output()).contains("RAG_API_KEY").contains(RAG_MESSAGE).contains(RAG_ACTION);
  }

  @Test
  void shortRagApiKeyNamesTheVariable() {
    Map<String, String> env = baseEnv();
    env.put("RAG_API_KEY", "short-secret-value-31-chars-xxx");
    env.put("GEMINI_API_KEY", "fake-gemini-key-value");
    JarProcess.Result result = JarProcess.run(env);
    assertThat(result.exitCode()).isNotZero();
    assertThat(result.output()).contains(RAG_MESSAGE).contains(RAG_ACTION);
    assertThat(result.output()).doesNotContain("short-secret-value-31-chars-xxx");
  }

  @Test
  void blankKeyFailsNamingTheVariable() {
    Map<String, String> env = baseEnv();
    env.put("GEMINI_API_KEY", "");
    JarProcess.Result result = JarProcess.run(env);
    assertThat(result.exitCode()).isNotZero();
    assertThat(result.output()).contains(KEY_MESSAGE).contains(KEY_ACTION);
  }

  @Test
  void missingDbUrlNamesTheVariable() {
    Map<String, String> env = baseEnv();
    env.remove("DB_URL");
    env.put("GEMINI_API_KEY", "fake-gemini-key-value");
    JarProcess.Result result = JarProcess.run(env);
    assertThat(result.exitCode()).isNotZero();
    assertThat(result.output()).contains("DB_URL environment variable is not set.");
  }

  @Test
  void unreachableDatabaseFailsWithoutLeakingSecrets() {
    Map<String, String> env = baseEnv();
    env.put("GEMINI_API_KEY", "fake-gemini-key-value");
    env.put("DB_URL", "jdbc:postgresql://127.0.0.1:1/rag");
    env.put("DB_PASSWORD", "super-secret-test-password");
    JarProcess.Result result = JarProcess.run(env);
    assertThat(result.exitCode()).isNotZero();
    assertThat(result.output())
        .doesNotContain("super-secret-test-password")
        .doesNotContain("fake-gemini-key-value");
  }
}
