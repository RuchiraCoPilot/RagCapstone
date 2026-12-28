package com.ragcapstone;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragcapstone.support.PgvectorTestDatabase;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

class DatabaseInitTest {

  private final PgvectorTestDatabase db = PgvectorTestDatabase.shared();

  private Connection connect(String user, String password) throws SQLException {
    return DriverManager.getConnection(db.jdbcUrl("rag"), user, password);
  }

  private Connection superuser() throws SQLException {
    return connect(PgvectorTestDatabase.SUPERUSER, PgvectorTestDatabase.SUPERUSER_PASSWORD);
  }

  private Connection app() throws SQLException {
    return connect(PgvectorTestDatabase.APP_USER, PgvectorTestDatabase.APP_PASSWORD);
  }

  private Connection readonly() throws SQLException {
    return connect(PgvectorTestDatabase.READONLY_USER, PgvectorTestDatabase.READONLY_PASSWORD);
  }

  @Test
  void appRoleIsNotSuperuserAndOwnsPublicSchema() throws SQLException {
    try (Connection c = superuser();
        Statement s = c.createStatement()) {
      try (ResultSet rs =
          s.executeQuery("SELECT rolsuper, rolcanlogin FROM pg_roles WHERE rolname = 'rag_app'")) {
        assertThat(rs.next()).isTrue();
        assertThat(rs.getBoolean("rolsuper")).isFalse();
        assertThat(rs.getBoolean("rolcanlogin")).isTrue();
      }
      try (ResultSet rs =
          s.executeQuery(
              "SELECT pg_get_userbyid(nspowner) FROM pg_namespace WHERE nspname = 'public'")) {
        assertThat(rs.next()).isTrue();
        assertThat(rs.getString(1)).isEqualTo("rag_app");
      }
    }
  }

  @Test
  void readonlyRoleHasStatsAccessButCannotWrite() throws SQLException {
    try (Connection c = superuser();
        Statement s = c.createStatement();
        ResultSet rs =
            s.executeQuery("SELECT pg_has_role('rag_readonly', 'pg_read_all_stats', 'member')")) {
      assertThat(rs.next()).isTrue();
      assertThat(rs.getBoolean(1)).isTrue();
    }
    try (Connection c = readonly();
        Statement s = c.createStatement()) {
      assertPermissionDenied(s, "CREATE TABLE t (id int)");
    }
  }

  @Test
  void vectorExtensionExistsInRagDatabase() throws SQLException {
    List<String> extensions = new ArrayList<>();
    try (Connection c = app();
        Statement s = c.createStatement();
        ResultSet rs = s.executeQuery("SELECT extname FROM pg_extension")) {
      while (rs.next()) {
        extensions.add(rs.getString(1));
      }
    }
    assertThat(extensions).contains("vector");
  }

  @Test
  void flywayV1AppliesAsAppRoleAndReadonlyCanSelectTheHistory() throws SQLException {
    Flyway.configure()
        .dataSource(
            db.jdbcUrl("rag"), PgvectorTestDatabase.APP_USER, PgvectorTestDatabase.APP_PASSWORD)
        .load()
        .migrate();

    try (Connection c = app();
        Statement s = c.createStatement();
        ResultSet rs =
            s.executeQuery(
                "SELECT version, success FROM flyway_schema_history WHERE version = '1'")) {
      assertThat(rs.next()).isTrue();
      assertThat(rs.getBoolean("success")).isTrue();
      assertThat(rs.next()).isFalse();
    }
    try (Connection c = readonly();
        Statement s = c.createStatement()) {
      try (ResultSet rs = s.executeQuery("SELECT count(*) FROM flyway_schema_history")) {
        assertThat(rs.next()).isTrue();
      }
      assertPermissionDenied(s, "DELETE FROM flyway_schema_history");
    }
  }

  private static void assertPermissionDenied(Statement s, String sql) {
    assertThatThrownBy(() -> s.execute(sql))
        .isInstanceOf(SQLException.class)
        .satisfies(e -> assertThat(((SQLException) e).getSQLState()).isEqualTo("42501"));
  }
}
