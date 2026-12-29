-- Spring AI PgVectorStore's table shape (id, content, metadata, embedding), plus audit columns and
-- a document_id generated from the metadata so a document's chunks can be found, joined and cascaded.
CREATE TABLE document_chunks (
    id          uuid         PRIMARY KEY,
    content     text,
    metadata    json,
    embedding   vector(768),
    created_at  timestamptz  NOT NULL DEFAULT now(),
    updated_at  timestamptz  NOT NULL DEFAULT now(),
    document_id uuid GENERATED ALWAYS AS ((metadata ->> 'documentId')::uuid) STORED NOT NULL,
    CONSTRAINT fk_document_chunks_document_id
        FOREIGN KEY (document_id) REFERENCES documents (id) ON DELETE CASCADE
);

CREATE INDEX idx_document_chunks_document_id ON document_chunks (document_id);
CREATE INDEX idx_document_chunks_embedding ON document_chunks USING hnsw (embedding vector_cosine_ops);
