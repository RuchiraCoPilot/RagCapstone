-- One row per upload that reached the service: hash, flags, counts and timing. Never a name or text.
CREATE TABLE ingestion_audit_records (
    id                      uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    request_id              text        NOT NULL,
    connector_id            text        NOT NULL,
    document_id             uuid,
    sha256                  text,
    media_type              text,
    decision                text        NOT NULL,
    reason                  text,
    document_flags          text[]      NOT NULL DEFAULT '{}',
    chunk_flag_counts       jsonb       NOT NULL DEFAULT '{}'::jsonb,
    redaction_counts        jsonb       NOT NULL DEFAULT '{}'::jsonb,
    signature_version       text,
    stored_chunk_count      integer     NOT NULL DEFAULT 0,
    quarantined_chunk_count integer     NOT NULL DEFAULT 0,
    latency_ms              bigint      NOT NULL DEFAULT 0,
    created_at              timestamptz NOT NULL DEFAULT now(),
    updated_at              timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ck_ingestion_audit_records_decision CHECK (
        decision IN ('STORED', 'PARTIALLY_QUARANTINED', 'QUARANTINED', 'REJECTED', 'FAILED'))
);

CREATE INDEX idx_ingestion_audit_records_created_at ON ingestion_audit_records (created_at);

ALTER TABLE quarantined_chunks
    ADD CONSTRAINT fk_quarantined_chunks_audit_record
        FOREIGN KEY (ingestion_audit_record_id) REFERENCES ingestion_audit_records (id);
