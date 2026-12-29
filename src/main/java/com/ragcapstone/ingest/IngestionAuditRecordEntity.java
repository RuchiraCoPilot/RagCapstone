package com.ragcapstone.ingest;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

/** One row per upload (RAG-05): hash, flags, counts and timing. Never a file name or any text. */
@Entity
@Table(name = "ingestion_audit_records")
public class IngestionAuditRecordEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Column(name = "request_id", nullable = false)
  private String requestId;

  @Column(name = "connector_id", nullable = false)
  private String connectorId;

  @Column(name = "document_id")
  private UUID documentId;

  private String sha256;

  @Column(name = "media_type")
  private String mediaType;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private IngestionDecision decision;

  private String reason;

  @JdbcTypeCode(SqlTypes.ARRAY)
  @Column(name = "document_flags", nullable = false, columnDefinition = "text[]")
  private List<String> documentFlags = List.of();

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "chunk_flag_counts", nullable = false, columnDefinition = "jsonb")
  private Map<String, Integer> chunkFlagCounts = Map.of();

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "redaction_counts", nullable = false, columnDefinition = "jsonb")
  private Map<String, Integer> redactionCounts = Map.of();

  @Column(name = "signature_version")
  private String signatureVersion;

  @Column(name = "stored_chunk_count", nullable = false)
  private int storedChunkCount;

  @Column(name = "quarantined_chunk_count", nullable = false)
  private int quarantinedChunkCount;

  @Column(name = "latency_ms", nullable = false)
  private long latencyMs;

  @CreationTimestamp
  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @UpdateTimestamp
  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  protected IngestionAuditRecordEntity() {}

  UUID id() {
    return id;
  }

  /** A row for an upload that has started: FAILED / IN_PROGRESS until {@link #finish} runs. */
  static IngestionAuditRecordEntity begun(String requestId, String connectorId) {
    IngestionAuditRecordEntity entity = new IngestionAuditRecordEntity();
    entity.requestId = requestId;
    entity.connectorId = connectorId;
    entity.decision = IngestionDecision.FAILED;
    entity.reason = "IN_PROGRESS";
    return entity;
  }

  void finish(IngestionAuditService.AuditFacts facts) {
    this.decision = facts.decision();
    this.reason = facts.reason();
    this.documentId = facts.documentId();
    this.sha256 = facts.sha256();
    this.mediaType = facts.mediaType();
    this.documentFlags = facts.documentFlags();
    this.chunkFlagCounts = facts.chunkFlagCounts();
    this.redactionCounts = facts.redactionCounts();
    this.signatureVersion = facts.signatureVersion();
    this.storedChunkCount = facts.storedChunkCount();
    this.quarantinedChunkCount = facts.quarantinedChunkCount();
    this.latencyMs = facts.latencyMs();
  }
}
