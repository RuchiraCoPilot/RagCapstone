package com.ragcapstone.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragcapstone.support.PgvectorTestDatabase;
import com.zaxxer.hikari.HikariDataSource;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class PgvectorStatusToolTest {

  private final PgvectorTestDatabase db = PgvectorTestDatabase.shared();
  private final List<HikariDataSource> pools = new ArrayList<>();

  @AfterEach
  void closePools() {
    pools.forEach(HikariDataSource::close);
  }

  private PgvectorStatusTool toolFor(String url, String user, String password) {
    HikariDataSource ds = new HikariDataSource();
    ds.setJdbcUrl(url);
    ds.setUsername(user);
    ds.setPassword(password);
    ds.setConnectionTimeout(3000);
    ds.setInitializationFailTimeout(-1);
    pools.add(ds);
    return new PgvectorStatusTool(new JdbcTemplate(ds));
  }

  private void migrateAsAppRole() {
    Flyway.configure()
        .dataSource(
            db.jdbcUrl("rag"), PgvectorTestDatabase.APP_USER, PgvectorTestDatabase.APP_PASSWORD)
        .load()
        .migrate();
  }

  @Test
  void reportsStatusAndTableStatsAsReadonlyRole() {
    migrateAsAppRole();
    PgvectorStatus status =
        toolFor(
                db.jdbcUrl("rag"),
                PgvectorTestDatabase.READONLY_USER,
                PgvectorTestDatabase.READONLY_PASSWORD)
            .checkPgvector();

    assertThat(status.databaseReachable()).isTrue();
    assertThat(status.postgresVersion()).startsWith("PostgreSQL 17");
    assertThat(status.pgvectorInstalled()).isTrue();
    assertThat(status.pgvectorVersion()).matches("\\d+\\.\\d+(\\.\\d+)?");
    assertThat(status.error()).isNull();
    assertThat(status.tables())
        .anySatisfy(t -> {
          assertThat(t.name()).isEqualTo("flyway_schema_history");
          assertThat(t.estimatedRowCount()).isGreaterThanOrEqualTo(0);
          assertThat(t.totalSizeBytes()).isGreaterThanOrEqualTo(0);
        });
  }

  @Test
  void databaseWithoutPgvector() {
    PgvectorStatus status =
        toolFor(
                db.jdbcUrl("postgres"),
                PgvectorTestDatabase.READONLY_USER,
                PgvectorTestDatabase.READONLY_PASSWORD)
            .checkPgvector();

    assertThat(status.databaseReachable()).isTrue();
    assertThat(status.pgvectorInstalled()).isFalse();
    assertThat(status.pgvectorVersion()).isNull();
    assertThat(status.error()).isNull();
  }

  @Test
  void unreachableDatabaseReturnsDataWithinTimeout() {
    PgvectorStatusTool tool = toolFor("jdbc:postgresql://127.0.0.1:1/rag", "u", "p");
    PgvectorStatus[] result = new PgvectorStatus[1];
    assertTimeoutPreemptively(Duration.ofSeconds(10), () -> result[0] = tool.checkPgvector());

    assertThat(result[0].databaseReachable()).isFalse();
    assertThat(result[0].postgresVersion()).isNull();
    assertThat(result[0].pgvectorInstalled()).isFalse();
    assertThat(result[0].pgvectorVersion()).isNull();
    assertThat(result[0].tables()).isEmpty();
    assertThat(result[0].error()).isEqualTo("connection refused");
  }

  @Test
  void wrongPasswordReportsAuthenticationFailure() throws Exception {
    PgvectorStatus status =
        toolFor(db.jdbcUrl("rag"), PgvectorTestDatabase.READONLY_USER, "not-the-password")
            .checkPgvector();

    assertThat(status.error()).isEqualTo("authentication failed");
    String json = new ObjectMapper().writeValueAsString(status);
    assertThat(json).doesNotContain("not-the-password").doesNotContain("jdbc:");
  }
}
