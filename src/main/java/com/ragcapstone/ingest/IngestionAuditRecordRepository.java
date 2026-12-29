package com.ragcapstone.ingest;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Audit rows. */
public interface IngestionAuditRecordRepository
    extends JpaRepository<IngestionAuditRecordEntity, UUID> {}
