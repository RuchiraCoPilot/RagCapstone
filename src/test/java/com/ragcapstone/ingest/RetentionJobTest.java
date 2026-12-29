package com.ragcapstone.ingest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ragcapstone.config.RetentionProperties;
import com.ragcapstone.support.IngestIntegrationTest;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

@ExtendWith(OutputCaptureExtension.class)
@TestPropertySource(properties = "rag.retention.batch-size=2")
class RetentionJobTest extends IngestIntegrationTest {

  @Autowired RetentionJob job;
  @MockitoSpyBean JdbcClient jdbcClient;

  private static Timestamp daysAgo(int days) {
    return Timestamp.from(Instant.now().minus(Duration.ofDays(days)));
  }

  private UUID audit(int ageDays) {
    UUID id = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO ingestion_audit_records (id, request_id, connector_id, decision, created_at)"
            + " VALUES (?, 'r', 'c', 'STORED', ?)",
        id,
        daysAgo(ageDays));
    return id;
  }

  private void quarantined(UUID auditId, int ageDays) {
    jdbc.update(
        "INSERT INTO quarantined_chunks (ingestion_audit_record_id, chunk_index, content, start_offset,"
            + " end_offset, token_count, tenant_id, sensitivity_label, allowed_roles, created_at)"
            + " VALUES (?, 0, 'x', 0, 1, 1, 'local', 'internal', '{reader}', ?)",
        auditId,
        daysAgo(ageDays));
  }

  private int count(String table) {
    return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
  }

  @Test
  void deletesOnlyExpiredQuarantinedChunks() {
    UUID audit = audit(1);
    quarantined(audit, 31);
    quarantined(audit, 29);
    job.run();
    assertThat(count("quarantined_chunks")).isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "SELECT created_at > now() - interval '30 days' FROM quarantined_chunks",
                Boolean.class))
        .isTrue();
  }

  @Test
  void deletesOnlyExpiredAuditRecords() {
    audit(91);
    audit(89);
    job.run();
    assertThat(count("ingestion_audit_records")).isEqualTo(1);
  }

  @Test
  void auditRowStillReferencedIsKept() {
    UUID audit = audit(91);
    quarantined(audit, 29);
    job.run();
    assertThat(count("ingestion_audit_records")).isEqualTo(1);
    assertThat(count("quarantined_chunks")).isEqualTo(1);
  }

  @Test
  void storedChunksAndDocumentsAreNeverDeleted() {
    UUID id = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO documents (id, name, sha256, media_type, chunk_count, quarantined_chunk_count,"
            + " last_ingested_at, created_at) VALUES (?, 'old', 'x', 'x', 1, 0, ?, ?)",
        id,
        daysAgo(100),
        daysAgo(100));
    jdbc.update(
        "INSERT INTO document_chunks (id, content, metadata, embedding, created_at)"
            + " VALUES (?, 'x', ?::jsonb, ?::vector, ?)",
        UUID.randomUUID(),
        "{\"documentId\":\"" + id + "\"}",
        "[" + "0,".repeat(767) + "0]",
        daysAgo(100));
    job.run();
    assertThat(count("documents")).isEqualTo(1);
    assertThat(count("document_chunks")).isEqualTo(1);
  }

  @Test
  void deletesInBoundedBatches() {
    UUID audit = audit(1);
    for (int i = 0; i < 5; i++) {
      quarantined(audit, 40);
    }
    clearInvocations(jdbcClient);
    job.run();
    assertThat(count("quarantined_chunks")).isZero();
    verify(jdbcClient, times(3)).sql(startsWith("DELETE FROM quarantined_chunks"));
  }

  @Test
  void logsCountsOnly(CapturedOutput out) {
    UUID audit = audit(91);
    quarantined(audit, 31);
    job.run();
    assertThat(out.getAll()).contains("quarantined=1").contains("audit=1");
  }

  @Test
  void swallowsFailuresAndLogsTheClassNameOnly(CapturedOutput out) {
    JdbcClient failing = mock(JdbcClient.class);
    when(failing.sql(anyString())).thenThrow(new IllegalStateException("secret-sql-detail"));
    RetentionJob broken =
        new RetentionJob(
            new RetentionProperties(Duration.ofDays(30), Duration.ofDays(90), "0 30 3 * * *", 2),
            failing,
            Clock.systemUTC());
    broken.run();
    assertThat(out.getAll()).contains("IllegalStateException").doesNotContain("secret-sql-detail");
  }

  @Test
  void jobIsNotScheduledInMcpProfile() {
    new ApplicationContextRunner()
        .withUserConfiguration(RetentionJob.class)
        .withBean(
            RetentionProperties.class,
            () ->
                new RetentionProperties(
                    Duration.ofDays(30), Duration.ofDays(90), "0 30 3 * * *", 2))
        .withBean(JdbcClient.class, () -> mock(JdbcClient.class))
        .withBean(Clock.class, Clock::systemUTC)
        .withPropertyValues("spring.profiles.active=mcp", "rag.retention.cron=0 30 3 * * *")
        .run(ctx -> assertThat(ctx).doesNotHaveBean(RetentionJob.class));
  }
}
