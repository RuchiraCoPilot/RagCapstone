package com.ragcapstone.mcp;

import java.net.ConnectException;
import java.sql.SQLException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Read-only database check for Claude Code. Never throws for an unreachable database. */
@Component
@Profile("mcp")
public class PgvectorStatusTool {

  private static final Logger LOG = LoggerFactory.getLogger(PgvectorStatusTool.class);

  /** PostgreSQL SQLSTATE class 28: invalid authorization specification. */
  private static final String SQLSTATE_INVALID_AUTHORIZATION = "28";

  /** PostgreSQL SQLSTATE class 08: connection exception. */
  private static final String SQLSTATE_CONNECTION_EXCEPTION = "08";

  private final JdbcTemplate jdbc;

  public PgvectorStatusTool(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  @Tool(
      name = "check_pgvector",
      description =
          "Read-only: reports whether the PGVector database is reachable, the PostgreSQL and"
              + " pgvector versions, and estimated row counts and sizes per table.")
  public PgvectorStatus checkPgvector() {
    try {
      String postgresVersion = jdbc.queryForObject("SELECT version()", String.class);
      List<String> vectorVersions =
          jdbc.queryForList(
              "SELECT extversion FROM pg_extension WHERE extname = 'vector'", String.class);
      List<PgvectorStatus.TableStat> tables =
          jdbc.query(
              "SELECT relname AS name, n_live_tup AS row_estimate,"
                  + " pg_total_relation_size(relid) AS total_size"
                  + " FROM pg_stat_user_tables WHERE schemaname = current_schema()"
                  + " ORDER BY relname",
              (rs, i) ->
                  new PgvectorStatus.TableStat(
                      rs.getString("name"), rs.getLong("row_estimate"), rs.getLong("total_size")));
      return new PgvectorStatus(
          true,
          postgresVersion,
          !vectorVersions.isEmpty(),
          vectorVersions.isEmpty() ? null : vectorVersions.get(0),
          tables,
          null);
    } catch (RuntimeException e) {
      String reason = reasonFor(e);
      LOG.warn("check_pgvector could not read the database: {}", reason);
      return PgvectorStatus.unreachable(reason);
    }
  }

  private static String reasonFor(Throwable failure) {
    boolean connection = false;
    boolean timeout = false;
    for (Throwable t = failure; t != null; t = t.getCause()) {
      if (t instanceof SQLException sql && sql.getSQLState() != null) {
        if (sql.getSQLState().startsWith(SQLSTATE_INVALID_AUTHORIZATION)) {
          return "authentication failed";
        }
        if (sql.getSQLState().startsWith(SQLSTATE_CONNECTION_EXCEPTION)) {
          connection = true;
        }
      }
      if (t instanceof ConnectException) {
        connection = true;
      }
      if (t.getMessage() != null && t.getMessage().contains("timed out")) {
        timeout = true;
      }
    }
    if (connection) {
      return "connection refused";
    }
    return timeout ? "connection timed out" : "database error";
  }
}
