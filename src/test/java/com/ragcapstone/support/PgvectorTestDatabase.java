package com.ragcapstone.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/**
 * A PostgreSQL + pgvector container built from the same image tag and init script that developers
 * run through docker-compose.yml.
 */
public final class PgvectorTestDatabase {

  public static final String APP_USER = "rag_app";
  public static final String APP_PASSWORD = "test-app-password";
  public static final String READONLY_USER = "rag_readonly";
  public static final String READONLY_PASSWORD = "test-readonly-password";
  public static final String SUPERUSER = "test";
  public static final String SUPERUSER_PASSWORD = "test-superuser-password";

  private static final Pattern IMAGE = Pattern.compile("image:\\s*(pgvector/pgvector:\\S+)");
  private static PgvectorTestDatabase shared;

  private final PostgreSQLContainer<?> container;

  private PgvectorTestDatabase() {
    DockerImageName image =
        DockerImageName.parse(readImage()).asCompatibleSubstituteFor("postgres");
    this.container =
        new PostgreSQLContainer<>(image)
            .withUsername(SUPERUSER)
            .withPassword(SUPERUSER_PASSWORD)
            .withEnv("RAG_APP_PASSWORD", APP_PASSWORD)
            .withEnv("RAG_READONLY_PASSWORD", READONLY_PASSWORD)
            .withCommand("postgres", "-c", "max_connections=300")
            .withCopyFileToContainer(
                MountableFile.forHostPath("docker/init/01-roles.sh", 0755),
                "/docker-entrypoint-initdb.d/01-roles.sh");
    this.container.start();
  }

  /** One container per JVM, started on first use and removed when the JVM exits. */
  public static synchronized PgvectorTestDatabase shared() {
    if (shared == null) {
      shared = new PgvectorTestDatabase();
    }
    return shared;
  }

  /** A fresh container the caller may stop. */
  public static PgvectorTestDatabase startNew() {
    return new PgvectorTestDatabase();
  }

  public String jdbcUrl(String database) {
    return "jdbc:postgresql://"
        + container.getHost()
        + ":"
        + container.getMappedPort(5432)
        + "/"
        + database;
  }

  public void stop() {
    container.stop();
  }

  private static String readImage() {
    try {
      Matcher m = IMAGE.matcher(Files.readString(Path.of("docker-compose.yml")));
      if (!m.find()) {
        throw new IllegalStateException("no pgvector image line in docker-compose.yml");
      }
      return m.group(1);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
