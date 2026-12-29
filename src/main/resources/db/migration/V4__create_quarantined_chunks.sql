-- The foreign key to ingestion_audit_records is added by V5, which creates that table.
-- Chunks held back from search. Kept without an embedding, for review, until the retention job removes them.
CREATE TABLE quarantined_chunks (
    id                        uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    ingestion_audit_record_id uuid        NOT NULL,
    document_id               uuid,
    chunk_index               integer     NOT NULL,
    content                   text        NOT NULL,
    start_offset              integer     NOT NULL,
    end_offset                integer     NOT NULL,
    page_number               integer,
    last_page_number          integer,
    token_count               integer     NOT NULL,
    chunk_flags               text[]      NOT NULL DEFAULT '{}',
    document_flags            text[]      NOT NULL DEFAULT '{}',
    tenant_id                 text        NOT NULL,
    sensitivity_label         text        NOT NULL,
    allowed_roles             text[]      NOT NULL,
    created_at                timestamptz NOT NULL DEFAULT now(),
    updated_at                timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT fk_quarantined_chunks_document
        FOREIGN KEY (document_id) REFERENCES documents (id) ON DELETE SET NULL
);

CREATE INDEX idx_quarantined_chunks_ingestion_audit_record_id ON quarantined_chunks (ingestion_audit_record_id);
CREATE INDEX idx_quarantined_chunks_document_id ON quarantined_chunks (document_id);
CREATE INDEX idx_quarantined_chunks_created_at ON quarantined_chunks (created_at);
