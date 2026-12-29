package com.ragcapstone.mcp;

import java.util.List;

/** What check_pgvector returns. Field names are part of the tool's contract. */
public record PgvectorStatus(
    boolean databaseReachable,
    String postgresVersion,
    boolean pgvectorInstalled,
    String pgvectorVersion,
    List<TableStat> tables,
    String error) {

  public record TableStat(String name, long estimatedRowCount, long totalSizeBytes) {}

  public static PgvectorStatus unreachable(String error) {
    return new PgvectorStatus(false, null, false, null, List.of(), error);
  }
}
