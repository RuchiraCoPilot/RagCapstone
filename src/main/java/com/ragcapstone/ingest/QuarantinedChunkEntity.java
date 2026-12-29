package com.ragcapstone.ingest;

import com.ragcapstone.ingestion.AccessTags;
import com.ragcapstone.ingestion.ChunkFlag;
import com.ragcapstone.ingestion.DocumentChunk;
import com.ragcapstone.ingestion.DocumentFlag;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

/** A chunk held back from search. It has no embedding. */
@Entity
@Table(name = "quarantined_chunks")
public class QuarantinedChunkEntity {

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Column(name = "ingestion_audit_record_id", nullable = false)
  private UUID ingestionAuditRecordId;

  @Column(name = "document_id")
  private UUID documentId;

  @Column(name = "chunk_index", nullable = false)
  private int chunkIndex;

  @Column(nullable = false)
  private String content;

  @Column(name = "start_offset", nullable = false)
  private int startOffset;

  @Column(name = "end_offset", nullable = false)
  private int endOffset;

  @Column(name = "page_number")
  private Integer pageNumber;

  @Column(name = "last_page_number")
  private Integer lastPageNumber;

  @Column(name = "token_count", nullable = false)
  private int tokenCount;

  @JdbcTypeCode(SqlTypes.ARRAY)
  @Column(name = "chunk_flags", nullable = false, columnDefinition = "text[]")
  private List<String> chunkFlags;

  @JdbcTypeCode(SqlTypes.ARRAY)
  @Column(name = "document_flags", nullable = false, columnDefinition = "text[]")
  private List<String> documentFlags;

  @Column(name = "tenant_id", nullable = false)
  private String tenantId;

  @Column(name = "sensitivity_label", nullable = false)
  private String sensitivityLabel;

  @JdbcTypeCode(SqlTypes.ARRAY)
  @Column(name = "allowed_roles", nullable = false, columnDefinition = "text[]")
  private List<String> allowedRoles;

  @CreationTimestamp
  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @UpdateTimestamp
  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  protected QuarantinedChunkEntity() {}

  static QuarantinedChunkEntity from(
      UUID auditRecordId,
      UUID documentIdOrNull,
      List<DocumentFlag> documentFlags,
      DocumentChunk chunk) {
    QuarantinedChunkEntity entity = new QuarantinedChunkEntity();
    entity.ingestionAuditRecordId = auditRecordId;
    entity.documentId = documentIdOrNull;
    entity.chunkIndex = chunk.chunkIndex();
    entity.content = chunk.text();
    entity.startOffset = chunk.startOffset();
    entity.endOffset = chunk.endOffset();
    entity.pageNumber = chunk.pageNumber();
    entity.lastPageNumber = chunk.lastPageNumber();
    entity.tokenCount = chunk.tokenCount();
    entity.chunkFlags = chunk.flags().stream().map(ChunkFlag::name).toList();
    entity.documentFlags = documentFlags.stream().map(DocumentFlag::name).toList();
    AccessTags access = chunk.access();
    entity.tenantId = access.tenantId();
    entity.sensitivityLabel = access.sensitivityLabel();
    entity.allowedRoles = access.allowedRoles();
    return entity;
  }
}
