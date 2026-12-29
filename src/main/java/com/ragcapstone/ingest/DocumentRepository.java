package com.ragcapstone.ingest;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Read access to stored documents. */
public interface DocumentRepository extends JpaRepository<DocumentEntity, UUID> {

  boolean existsByName(String name);

  @Query("select d.id from DocumentEntity d where d.name = :name")
  Optional<UUID> findIdByName(@Param("name") String name);
}
