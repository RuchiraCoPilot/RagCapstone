# TKT-1 — Project foundation (Spring Boot, PGVector, MCP debug tools)

## Summary for product

**What the customer can do**
- Nothing new yet for end users. This lays the base that the question-answering system will be built on.
- A developer can start the system on their own computer with a local database and confirm it is working.
- A developer using Claude Code can ask two debugging questions: "is the database running, and what is in it?" and "which model does the system use to make text searchable?"

**What they'll see**
- A simple health check that says "up" when the system and its database are working, and "down" when the database can't be reached.
- If the Google Gemini key has not been provided, the system refuses to start and says exactly which setting is missing.
- In Claude Code, the database check answers whether the database is reachable, which versions it runs, and how many rows and how much space each table uses. The model check answers the model name and its size setting.

**Rules and limits**
- Everything runs locally, for one person, with non-confidential sample documents.
- Keys and passwords are only ever supplied from the developer's environment; they are never saved in the project or written to logs.
- The debugging tools only look; they never change the database, and never show the contents of stored documents.
- The model choices and their settings are kept in one settings file, not in the program itself.

**Not included**
- Adding documents, asking questions, or any answers from documents.
- Any web screens, logins, or cloud hosting.

**Decisions that affect the product**
- Documents and questions will be compared using Google's text-matching model at a reduced size, which keeps storage small and searches fast.
- The database tool works even when the main system is switched off, so it can tell a developer when the database itself is down.
- The table that will hold document pieces is created later, together with the feature that adds documents.

## Context

RagCapstone is a training capstone, built to production standards and run locally: it will answer from our own documents, show where each answer came from, and say it doesn't know when the documents don't cover the question. The repository currently holds only a README. This ticket creates the working base every later story builds on: the application skeleton, a local PGVector database, a health check, a fail-fast check for the Gemini API key, and a project MCP server Claude Code can use to debug the database and the embedding setup.

The ticket fixes the stack: Java 21, Maven, Spring Boot 3, Spring AI, Spring Data JPA, PostgreSQL with PGVector (Apache Tika later, for ingestion); generation model `gemini-2.5-flash` at temperature 0.1; one Gemini embedding model for documents and queries; the app reaches Gemini only through Spring AI; model names and tuning values live in `application.yml`; API keys come only from environment variables and are never committed or logged; document and chunk content is never logged.

## Repos

| Order | Repo | What changes | Stack |
|---|---|---|---|
| 1 | RagCapstone | New Spring Boot app at the root: Maven build, config, GEMINI_API_KEY check, Actuator health, Docker Compose PGVector with init script, Flyway V1, `mcp` profile with the two MCP tools, `.mcp.json`, README. Carries this design and the plan. | `.` → Spring Boot |

SampleRepoAIDLC_FE is untouched: it is an unrelated Angular habit-tracker frontend.

## Decisions made during design

| # | Decision | Chosen | Why |
|---|---|---|---|
| 1 | Repos touched | RagCapstone only | The ticket asks for one backend repository; the frontend repo is unrelated. |
| 2 | Stack | `backend/java/springboot` at `.` | Named by the ticket; chosen in the stack step. |
| 3 | Java / Spring Boot versions | Java 21, Spring Boot 3.5.x, Spring AI 1.1.x | The ticket's constraints override the stack guide's SPRING-01 (Java 25 / Spring Boot 4.2); Spring AI 1.x targets Spring Boot 3. |
| 4 | Where the MCP server runs | Same jar, `mcp` Spring profile, stdio, launched by Claude Code from `.mcp.json` | Works while the app is down, reads the same config, opens no port (so no login is needed under API-27). |
| 5 | Embedding model | `gemini-embedding-001`, 768 dimensions | Fits PGVector's standard HNSW index (max 2000 dimensions) and keeps storage small. |
| 6 | Tables in this ticket | Only the `vector` extension (Flyway V1) | The chunk table's shape is designed with ingestion. |
| 7 | Database roles | `rag_app` (schema owner, not superuser) for the app; `rag_readonly` for the MCP server | DATA-31: least privilege, read-only credentials for a read-only service. |
| 8 | Missing-key check | Validated config record + Spring Boot `FailureAnalyzer` naming `GEMINI_API_KEY` | Satisfies AC2 with a clear message and no value printed. |
| 9 | Actuator | Only `health`, details and components hidden, bound to 127.0.0.1 | SPRING-08 (declared here), API-27 (public health returns no internal detail). |
| 10 | Base package | `com.ragcapstone` | Agent's call; the stack guide leaves it open. |

## Architecture

One Spring Boot application, started in one of two modes from the same jar:

- **App mode** (default profile): web server on 127.0.0.1, JPA + Flyway against PostgreSQL as `rag_app`, Spring AI Gemini chat and embedding beans configured (not called), Actuator health.
- **MCP mode** (`mcp` profile): no web server, plain JDBC against PostgreSQL as `rag_readonly`, Spring AI MCP server over stdio exposing two read-only tools. Claude Code launches this process itself.

PostgreSQL with the pgvector extension runs in Docker Compose, reachable only on 127.0.0.1:5432.

```
Claude Code ──stdio──> java -jar ragcapstone.jar --spring.profiles.active=mcp ──JDBC (rag_readonly)──┐
                                                                                                  ├─> PostgreSQL + pgvector (Docker, 127.0.0.1:5432)
Developer ──HTTP──> /actuator/health <── app mode (default profile) ──JDBC (rag_app)──────────────┘
```

## Components

### RagCapstone

- **Build** — `pom.xml` with the Maven wrapper committed (`mvnw`, `.mvn/`), Java 21, Spring Boot 3.5.x parent, Spring AI 1.1.x BOM, `finalName` `ragcapstone` so the jar is `target/ragcapstone.jar`. Dependencies, only what this ticket uses (OSS-14): `spring-boot-starter-web`, `-actuator`, `-data-jpa`, `-validation`, `postgresql`, `flyway-core` + `flyway-database-postgresql`, Spring AI Google GenAI chat and embedding starters, Spring AI MCP server starter (stdio). Test: `spring-boot-starter-test`, Testcontainers (PostgreSQL, JUnit 5), `spring-boot-testcontainers`, MCP Java SDK client for the end-to-end test. Spotless with google-java-format (SPRING-13). Every version from a BOM or a property, current stable releases (OSS-04/05), licenses checked (OSS-16+).
- **`Application.java`** — `@SpringBootApplication` entry point in `com.ragcapstone`.
- **`application.yml`** — non-secret defaults only: Spring AI keys for `gemini-2.5-flash` (temperature 0.1) and `gemini-embedding-001` (768 dimensions); API key bound from `${GEMINI_API_KEY:}`; datasource from `${DB_URL}`, `${DB_USERNAME}`, `${DB_PASSWORD}` with no fallback values (DATA-28); `spring.jpa.hibernate.ddl-auto: validate`; `spring.jackson.deserialization.fail-on-unknown-properties: true`; `server.address: 127.0.0.1`; `server.server-header: ""`; `server.error.include-stacktrace: never`; Actuator `management.endpoints.web.exposure.include: health`, `show-details: never`, `show-components: never`; structured JSON console logs. The exact Spring AI property names are the plan's to confirm against Spring AI 1.1.
- **`application-mcp.yml`** — `spring.main.web-application-type: none`, banner off, console logging off and logs to a git-ignored file (stdout belongs to the MCP protocol), Flyway disabled, JPA/Hibernate auto-configuration excluded, Gemini chat/embedding auto-configuration disabled (no `GEMINI_API_KEY` needed), datasource user/password from `${MCP_DB_USERNAME}` / `${MCP_DB_PASSWORD}`, Hikari connection timeout 3 s and initialization that does not fail startup when the database is down, Spring AI MCP server stdio enabled with server name `rag-debug`.
- **`config/GeminiProperties`** — `@ConfigurationProperties` record, `@Validated`, with `@NotBlank apiKey` bound to the same value as Spring AI's key. Active outside the `mcp` profile only.
- **`config/MissingGeminiKeyFailureAnalyzer`** — a Spring Boot `FailureAnalyzer` (registered in `META-INF/spring.factories`) that turns the validation failure for that field into the description "GEMINI_API_KEY environment variable is not set." and the action "Set GEMINI_API_KEY before starting the application." It never includes any value.
- **`error/`** — error types and one `@RestControllerAdvice` mapping 404, 405, malformed JSON and other client errors to the org error envelope, never 500 for a client error, never a stack trace (SPRING-06, error-handling conventions).
- **`web/RequestIdFilter`** — one request ID per request in the MDC and the `X-Request-Id` response header (SPRING-07).
- **`mcp/PgvectorStatusTool`** — the `check_pgvector` tool (`mcp` profile only). Uses `JdbcTemplate` with fixed, parameter-free catalog queries: `SELECT version()`, `pg_extension` for `vector`, and `pg_stat_user_tables` joined with `pg_total_relation_size` for tables in the current schema. Catches connection failures and returns them as data.
- **`mcp/EmbeddingModelInfoTool`** — the `get_embedding_model_info` tool (`mcp` profile only). Reads model and dimensions from the bound configuration; no network call.
- **`mcp/McpToolsConfig`** — registers both tools with the Spring AI MCP server (`mcp` profile only).
- **`src/main/resources/db/migration/V1__enable_pgvector.sql`** — `CREATE EXTENSION IF NOT EXISTS vector;` with its reversal (`DROP EXTENSION IF EXISTS vector;`) kept alongside as an undo script, as the database conventions require.
- **`docker-compose.yml`** — service `postgres`, image `pgvector/pgvector:pg17` pinned to an exact tag, port `127.0.0.1:5432:5432`, named volume, health check (`pg_isready`), env from `.env`, init script mounted at `/docker-entrypoint-initdb.d/`.
- **`docker/init/01-roles.sh`** — runs once as the container superuser: creates database `rag`, role `rag_app` (login, not superuser, owner of the `public` schema in `rag`), role `rag_readonly` (login, `CONNECT` and `USAGE`, `SELECT` on current and future tables, member of `pg_read_all_stats`), and `CREATE EXTENSION vector` in `rag`. Passwords come from the container's environment (`RAG_APP_PASSWORD`, `RAG_READONLY_PASSWORD`); none are written in the script.
- **`.env.example`** — every variable with placeholder values: `POSTGRES_PASSWORD`, `RAG_APP_PASSWORD`, `RAG_READONLY_PASSWORD`, `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `MCP_DB_USERNAME`, `MCP_DB_PASSWORD`, `GEMINI_API_KEY`. `.env` and its variants are in `.gitignore` (DATA-40), along with `target/` and the MCP log file.
- **`.mcp.json`** — registers server `rag-debug`: command `java`, args `-jar target/ragcapstone.jar --spring.profiles.active=mcp`, env `DB_URL`, `MCP_DB_USERNAME`, `MCP_DB_PASSWORD` passed as `${VAR}` references, never literal values.
- **`README.md`** — setup (copy `.env.example`, `docker compose up -d`), run (`./mvnw spring-boot:run`), health check, build the jar before using the MCP tools, the variables Claude Code's shell needs, and test (`./mvnw verify`).

## Interfaces

RagCapstone is the only touched repo; no interface between repos. Its external interfaces:

**HTTP — `GET http://127.0.0.1:8080/actuator/health`** (public, no internal detail)
- Database reachable: `200` `{"status":"UP"}`
- Database unreachable: `503` `{"status":"DOWN"}`

**Startup failure — missing or blank `GEMINI_API_KEY`** (app mode)
- The process exits non-zero before the web server starts; the failure report reads `GEMINI_API_KEY environment variable is not set.` with action `Set GEMINI_API_KEY before starting the application.`

**MCP (stdio), server `rag-debug`**

`check_pgvector` — no input. Output:
```json
{
  "databaseReachable": true,
  "postgresVersion": "PostgreSQL 17.x ...",
  "pgvectorInstalled": true,
  "pgvectorVersion": "0.8.x",
  "tables": [
    { "name": "flyway_schema_history", "estimatedRowCount": 1, "totalSizeBytes": 49152 }
  ],
  "error": null
}
```
When the database can't be reached: `databaseReachable: false`, `postgresVersion: null`, `pgvectorInstalled: false`, `pgvectorVersion: null`, `tables: []`, `error`: a short reason such as `"connection refused"` or `"authentication failed"`, never credentials or a stack trace. The tool itself never fails for an unreachable database.

`get_embedding_model_info` — no input. Output:
```json
{ "provider": "Google Gemini via Spring AI", "model": "gemini-embedding-001", "dimensions": 768 }
```
Values come from `application.yml`; no call to Gemini.

**Environment variables** — app mode: `GEMINI_API_KEY`, `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`. MCP mode: `DB_URL`, `MCP_DB_USERNAME`, `MCP_DB_PASSWORD`. Docker Compose: `POSTGRES_PASSWORD`, `RAG_APP_PASSWORD`, `RAG_READONLY_PASSWORD`.

## Data flow

1. `docker compose up -d` starts PostgreSQL; on first start the init script creates the `rag` database, both roles and the `vector` extension.
2. App mode start: configuration binds; if `GEMINI_API_KEY` is missing or blank, validation fails and the FailureAnalyzer reports it, and the process exits. Otherwise the datasource connects as `rag_app`, Flyway applies V1 (a no-op if the extension exists), Hibernate validates, and the web server starts on 127.0.0.1.
3. `/actuator/health` runs the database health indicator and returns UP or DOWN only.
4. Claude Code starts the jar in the `mcp` profile over stdio. On `check_pgvector` it opens a JDBC connection as `rag_readonly` (3 s timeout), reads catalog and statistics views, and returns the result; on failure it returns the unreachable shape. On `get_embedding_model_info` it returns the configured model and dimensions.

No document or chunk content exists or is read in this ticket.

## Error handling

- Missing/blank `GEMINI_API_KEY` → startup failure naming the variable (FailureAnalyzer); the value is never logged.
- Missing `DB_URL`/`DB_USERNAME`/`DB_PASSWORD` → startup fails with Spring's unresolved-placeholder error naming the property; no default value is used.
- Database unreachable at app start → Flyway fails and the app exits with a connection error at ERROR level; once running, a lost database turns health DOWN.
- HTTP client errors → org error envelope with `X-Request-Id`, logged at WARN; server errors → envelope with a generic message, logged at ERROR with context; no stack traces in responses.
- MCP tools → connection and SQL failures are caught at the tool boundary and returned as data (`databaseReachable: false`, short `error`), logged to the MCP log file at WARN without credentials.
- Logs never contain the API key, passwords, connection strings with credentials, or document content (DATA-33).

## Testing

### RagCapstone

All tests use Testcontainers with the same pinned `pgvector/pgvector` image; no test calls Gemini or any external service. `./mvnw verify` and `./mvnw spotless:check` must pass.

- **AC1** — `@SpringBootTest` (random port) against the container with a fake `GEMINI_API_KEY`: the context starts, Flyway history shows V1 applied, the `vector` extension exists, and `GET /actuator/health` returns `200` with exactly `{"status":"UP"}`. A second case stops the container and expects `503` `{"status":"DOWN"}`.
- **AC2** — starting the application with `GEMINI_API_KEY` absent, and again with it blank, fails; the failure analysis description names `GEMINI_API_KEY`, and the output contains no key value.
- **AC3, `check_pgvector`** — against the container (as a read-only role): `databaseReachable` true, `pgvectorInstalled` true with a version, `tables` includes `flyway_schema_history` with non-negative counts and sizes. Against an unreachable URL: returns the unreachable shape within the timeout, without throwing.
- **AC3, `get_embedding_model_info`** — returns `gemini-embedding-001` and `768` from config; an overridden test property changes the result, proving it is read from configuration.
- **MCP end to end** — during `verify`, launch `target/ragcapstone.jar` in the `mcp` profile, connect with the MCP Java SDK stdio client, list the tools (exactly the two), and call both against the container.
- **Base wiring** — unknown route returns the error envelope with 404 and an `X-Request-Id` header; responses carry no `Server` header.

## Out of scope

- Document ingestion, chunking, Apache Tika, the chunk/vector table, and the PGVector vector-store module (next stories).
- Query, retrieval and answer generation; any call to Gemini.
- Web UI, login/authentication, cloud deployment.
- Chunk size, overlap, top-k and similarity threshold settings (added with the stories that use them).
- Any change to SampleRepoAIDLC_FE.
