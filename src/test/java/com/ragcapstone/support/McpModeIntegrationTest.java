package com.ragcapstone.support;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Base for in-process tests of the mcp profile: no web server, no stdio transport, the read-only
 * database role, schema created beforehand as the app role (Flyway is off in this profile).
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.NONE,
    properties = {
      "spring.ai.mcp.server.enabled=false",
      "spring.ai.google.genai.embedding.api-key=test-key",
      "GEMINI_API_KEY=test-key"
    })
@ActiveProfiles("mcp")
public abstract class McpModeIntegrationTest {

  static {
    PgvectorTestDatabase db = PgvectorTestDatabase.shared();
    Flyway.configure()
        .dataSource(
            db.jdbcUrl("rag"), PgvectorTestDatabase.APP_USER, PgvectorTestDatabase.APP_PASSWORD)
        .load()
        .migrate();
  }

  /** Writes test rows as the app role (the server under test only has the read-only role). */
  protected RetrievalTestData data;

  @BeforeEach
  void prepareTestData() {
    DriverManagerDataSource ds =
        new DriverManagerDataSource(
            PgvectorTestDatabase.shared().jdbcUrl("rag"),
            PgvectorTestDatabase.APP_USER,
            PgvectorTestDatabase.APP_PASSWORD);
    new JdbcTemplate(ds).execute("TRUNCATE ingestion_audit_records, documents CASCADE");
    data = new RetrievalTestData(ds);
  }

  @DynamicPropertySource
  static void database(DynamicPropertyRegistry registry) {
    PgvectorTestDatabase db = PgvectorTestDatabase.shared();
    registry.add("spring.datasource.url", () -> db.jdbcUrl("rag"));
    registry.add("spring.datasource.username", () -> PgvectorTestDatabase.READONLY_USER);
    registry.add("spring.datasource.password", () -> PgvectorTestDatabase.READONLY_PASSWORD);
    registry.add("spring.datasource.hikari.maximum-pool-size", () -> "4");
    registry.add("spring.datasource.hikari.minimum-idle", () -> "1");
  }
}
