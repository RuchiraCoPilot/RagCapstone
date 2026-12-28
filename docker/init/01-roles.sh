#!/bin/bash
set -euo pipefail

: "${RAG_APP_PASSWORD:?RAG_APP_PASSWORD must be set}"
: "${RAG_READONLY_PASSWORD:?RAG_READONLY_PASSWORD must be set}"

psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres \
  -v app_password="$RAG_APP_PASSWORD" -v readonly_password="$RAG_READONLY_PASSWORD" <<'SQL'
CREATE ROLE rag_app LOGIN PASSWORD :'app_password' NOSUPERUSER NOCREATEDB NOCREATEROLE;
CREATE ROLE rag_readonly LOGIN PASSWORD :'readonly_password' NOSUPERUSER NOCREATEDB NOCREATEROLE;
GRANT pg_read_all_stats TO rag_readonly;
CREATE DATABASE rag OWNER rag_app;
REVOKE ALL ON DATABASE rag FROM PUBLIC;
GRANT CONNECT ON DATABASE rag TO rag_readonly;
\connect rag
CREATE EXTENSION IF NOT EXISTS vector;
ALTER SCHEMA public OWNER TO rag_app;
GRANT USAGE ON SCHEMA public TO rag_readonly;
ALTER DEFAULT PRIVILEGES FOR ROLE rag_app IN SCHEMA public GRANT SELECT ON TABLES TO rag_readonly;
SQL
