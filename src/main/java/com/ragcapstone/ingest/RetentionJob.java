package com.ragcapstone.ingest;

import com.ragcapstone.config.RetentionProperties;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * DATA-03: deletes quarantined chunks and audit records past their retention, in bounded batches.
 * Stored chunks and documents are never touched. A failure is logged and left for the next run.
 */
@Component
@Profile("!mcp")
public class RetentionJob {

  private static final Logger LOG = LoggerFactory.getLogger(RetentionJob.class);

  private static final String DELETE_QUARANTINED =
      "DELETE FROM quarantined_chunks WHERE id IN (SELECT id FROM quarantined_chunks"
          + " WHERE created_at < :cutoff ORDER BY created_at LIMIT :n)";

  /** An audit row a remaining quarantined chunk still points to is kept. */
  private static final String DELETE_AUDIT =
      "DELETE FROM ingestion_audit_records WHERE id IN (SELECT a.id FROM ingestion_audit_records a"
          + " WHERE a.created_at < :cutoff AND NOT EXISTS (SELECT 1 FROM quarantined_chunks q"
          + " WHERE q.ingestion_audit_record_id = a.id) ORDER BY a.created_at LIMIT :n)";

  private final RetentionProperties props;
  private final JdbcClient jdbc;
  private final Clock clock;

  public RetentionJob(RetentionProperties props, JdbcClient jdbc, Clock clock) {
    this.props = props;
    this.jdbc = jdbc;
    this.clock = clock;
  }

  @Scheduled(cron = "${rag.retention.cron}")
  public void run() {
    try {
      int quarantined = deleteInBatches(DELETE_QUARANTINED, props.quarantinedChunks());
      int audit = deleteInBatches(DELETE_AUDIT, props.auditRecords());
      LOG.info("Retention run finished quarantined={} audit={}", quarantined, audit);
    } catch (RuntimeException e) {
      LOG.error("Retention run failed exception={}", e.getClass().getSimpleName());
    }
  }

  private int deleteInBatches(String sql, java.time.Duration keepFor) {
    OffsetDateTime cutoff =
        OffsetDateTime.ofInstant(clock.instant().minus(keepFor), ZoneOffset.UTC);
    int total = 0;
    int deleted;
    do {
      deleted = jdbc.sql(sql).param("cutoff", cutoff).param("n", props.batchSize()).update();
      total += deleted;
    } while (deleted == props.batchSize());
    return total;
  }
}
