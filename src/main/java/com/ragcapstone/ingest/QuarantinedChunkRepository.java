package com.ragcapstone.ingest;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/** Held-back chunks. */
public interface QuarantinedChunkRepository extends JpaRepository<QuarantinedChunkEntity, UUID> {}
