ALTER TABLE IF EXISTS quarantined_chunks DROP CONSTRAINT IF EXISTS fk_quarantined_chunks_audit_record;
DROP TABLE IF EXISTS ingestion_audit_records;
