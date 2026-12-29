# RagCapstone
It is a training capstone: built to production standards, run locally. This system answers from our own documents, shows where each answer came from, and says it doesn't know when the documents don't cover the question. 

## Prerequisites

- JDK 21
- Docker with Compose (or Podman with a Compose provider; the Compose file is standard Compose)
- A Google Gemini API key

## Setup

```bash
cp .env.example .env
```

Edit the placeholders in `.env`. Keep `DB_PASSWORD` equal to `RAG_APP_PASSWORD` and `MCP_DB_PASSWORD` equal to `RAG_READONLY_PASSWORD`, and set `GEMINI_API_KEY` to a real key. Then start the database:

```bash
docker compose up -d
```

The init script that creates the `rag` database, the `rag_app` and `rag_readonly` roles and the `vector` extension runs only on the first start of an empty volume. To reset it: `docker compose down -v`.

## Export the variables

Spring Boot does not read `.env`. Export the variables in the shell you start the app from.

Bash:

```bash
set -a; source .env; set +a
```

PowerShell:

```powershell
Get-Content .env | Where-Object { $_ -match '^\s*[^#\s].*=' } | ForEach-Object {
  $name, $value = $_ -split '=', 2
  Set-Item -Path "Env:$($name.Trim())" -Value $value.Trim()
}
```

## Run and check health

```bash
./mvnw spring-boot:run
curl http://127.0.0.1:8080/actuator/health
```

The response is `{"status":"UP"}`. When the database is unreachable it is `503` with `{"status":"DOWN"}`. Without `GEMINI_API_KEY` the app refuses to start and the error names that variable. The same goes for `DB_URL`, `DB_USERNAME` and `DB_PASSWORD`: they have no defaults.

## Project MCP server for Claude Code

The same jar runs as a read-only MCP server (profile `mcp`, over stdio) that Claude Code can use for debugging.

1. Build the jar: `./mvnw -DskipTests package`
2. Export `DB_URL`, `MCP_DB_USERNAME` and `MCP_DB_PASSWORD` in the shell Claude Code is started from.
3. Open the project in Claude Code and approve the `rag-debug` server from `.mcp.json`.

Tools:

- `check_pgvector`: whether the database is reachable, the PostgreSQL and pgvector versions, and estimated rows and sizes per table. Read-only.
- `get_embedding_model_info`: the embedding provider, model and dimensions from `application.yml`.

The server needs no Gemini key. Its log is `logs/mcp.log` (git-ignored).

## Ingestion

`DocumentProcessingService.process(List<DocumentSource>)` turns PDF, DOCX, PPTX and HTML files into text chunks that can be traced back to their source. The file type is detected from the content, never from the file name. Anything else is skipped with a clear message, and a corrupt or encrypted file never stops the rest of the batch.

Each chunk carries its document ID, chunk index, character offsets, document name and, for PDFs, its first and last page. Chunks hold at most 512 tokens, end at a sentence break where they can, and overlap by 50 tokens. These and the other limits are settings in `src/main/resources/application.yml`:

| Setting | Default | Meaning |
|---|---|---|
| `rag.chunking.chunk-size-tokens` | `512` | Largest chunk, in cl100k_base tokens |
| `rag.chunking.overlap-tokens` | `50` | Largest overlap between neighbouring chunks; must be smaller than the chunk size |
| `rag.ingestion.max-extracted-characters` | `2000000` | Text limit per document; a larger one is skipped |
| `rag.ingestion.parse-timeout` | `60s` | Time limit for reading one document |
| `rag.ingestion.access.*` | `local` / `internal` / `[reader]` | Access tags copied onto every chunk |
| `rag.screening.boundary-window-tokens` | `50` | Tokens on each side of a chunk boundary that are scanned |
| `rag.screening.density-threshold` | `0.05` | Share of injection-phrase tokens above which a chunk is flagged |

- The result is returned in memory. Nothing is stored, embedded or exposed over HTTP until TKT-3.
- Offsets are character positions in the cleaned, redacted text, not in the original file.
- Personal data and secrets are replaced by markers such as `[REDACTED:EMAIL]` before the text is chunked.
- Documents and chunks that look like prompt injection, or contain hidden text, are only marked here. They must be quarantined once storage exists (TKT-3).
- Logs never contain document text, metadata or redacted values. Redaction counts and screening decisions go to the `ragcapstone.security` logger.
- Run the tests with `./mvnw verify`.

## Tests

```bash
./mvnw verify            # unit tests, Testcontainers tests and the jar-based end-to-end tests (needs a container runtime)
./mvnw spotless:check    # formatting check
./mvnw spotless:apply    # fix formatting
```

No test calls Gemini or any external service.

## Configuration

| Variable | Used by | Purpose |
|---|---|---|
| `POSTGRES_PASSWORD` | Compose | PostgreSQL superuser password |
| `RAG_APP_PASSWORD` | Compose | Password of the `rag_app` role |
| `RAG_READONLY_PASSWORD` | Compose | Password of the `rag_readonly` role |
| `DB_URL` | App | JDBC URL of the `rag` database |
| `DB_USERNAME` | App | Database user, `rag_app` |
| `DB_PASSWORD` | App | Database password, same as `RAG_APP_PASSWORD` |
| `MCP_DB_USERNAME` | MCP server | Read-only database user, `rag_readonly` |
| `MCP_DB_PASSWORD` | MCP server | Same as `RAG_READONLY_PASSWORD` |
| `GEMINI_API_KEY` | App | Google Gemini API key (required) |

Model names, temperature and embedding dimensions live in `src/main/resources/application.yml`. Secrets are never committed. The `rag.*` ingestion settings are described under [Ingestion](#ingestion).
