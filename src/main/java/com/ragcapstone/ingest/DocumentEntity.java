package com.ragcapstone.ingest;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * A stored document, identified by its file name. Rows are written by {@link DocumentWriter} (one
 * native upsert that also takes the row lock); this mapping serves reads and the schema check.
 */
@Entity
@Table(name = "documents")
public class DocumentEntity {

  @Id private UUID id;

  @Column(nullable = false, unique = true)
  private String name;

  @Column(nullable = false)
  private String sha256;

  @Column(name = "media_type", nullable = false)
  private String mediaType;

  @Column(name = "page_count")
  private Integer pageCount;

  @Column(name = "chunk_count", nullable = false)
  private int chunkCount;

  @Column(name = "quarantined_chunk_count", nullable = false)
  private int quarantinedChunkCount;

  @Column(name = "last_ingested_at", nullable = false)
  private Instant lastIngestedAt;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  protected DocumentEntity() {}
}
