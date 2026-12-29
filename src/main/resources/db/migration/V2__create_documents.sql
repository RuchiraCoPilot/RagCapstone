CREATE TABLE documents (
    id                      uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    name                    text        NOT NULL,
    sha256                  text        NOT NULL,
    media_type              text        NOT NULL,
    page_count              integer,
    chunk_count             integer     NOT NULL,
    quarantined_chunk_count integer     NOT NULL,
    last_ingested_at        timestamptz NOT NULL,
    created_at              timestamptz NOT NULL DEFAULT now(),
    updated_at              timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT uq_documents_name UNIQUE (name)
);
