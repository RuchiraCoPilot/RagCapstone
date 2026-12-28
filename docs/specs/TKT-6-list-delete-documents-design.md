# TKT-6 — List and delete documents

## Summary for product

**What the customer can do**
- See every document the system answers from.
- Delete any document, so the system stops answering from it straight away.

**What they'll see**
- A list of documents, newest first, 20 per page by default (up to 100 per page). Each entry shows the document's identity, its name, its type (for example PDF), how many searchable pieces it has, and when its current version was uploaded.
- An empty list when nothing has been uploaded yet.
- After a delete: a plain success with nothing else returned. The document disappears from the list, and later answers never use it.
- A clear "not found" message when deleting a document that doesn't exist or was already deleted.
- A clear message for a wrong or missing access key, or for too many requests in a short time.

**Rules and limits**
- Both listing and deleting need the same access key as uploading.
- At most 60 list or delete requests per minute (counted together), per computer and per access key. Uploads keep their own separate limit.
- Deleting is permanent: the document, all its searchable pieces and any pieces held back for review are removed together. There is no undo and no recycle bin.
- Either everything for the document is removed or nothing is. A failure part-way leaves the document exactly as it was.
- Document names and text are never written to the system's logs.

**Not included**
- Changing or renaming a document (upload it again under the same name to replace it).
- Logins or different permissions for different people.
- A screen or web page. These are web addresses for scripts and tools.
- Restoring a deleted document.

**Decisions that affect the product**
- The same access key that allows uploads also allows deleting. There is no separate "admin" key, because the system has one user.
- Deleting removes the document for good, rather than hiding it and cleaning up later.
- Pieces held back for review are deleted with the document, so nothing of its text stays behind.
- Listing and deleting allow up to 60 requests a minute, so a script can page through a full library of 500 documents.

## Context

RagCapstone is a training capstone, built to production standards and run locally. It answers from our own documents, shows where each answer came from, and says it doesn't know when the documents don't cover the question. This ticket adds two endpoints, so the user controls what the system answers from:
- `GET /api/documents` lists the stored documents.
- `DELETE /api/documents/{id}` removes one document and all its chunks in one transaction.

The ticket fixes the stack and the rules:
- Java 21, Maven, Spring Boot 3, Spring AI, Spring Data JPA, PostgreSQL with PGVector.
- API keys come from environment variables only and are never logged. Document and chunk content is never logged.
- One backend repository; local, single-user use with non-confidential sample documents.
- Updating documents, login and user roles are out of scope.

**What this builds on.** Two designs whose code is not merged yet:
- **TKT-1** (`docs/specs/TKT-1-project-foundation-design.md`):
  - Spring Boot 3.5.x, package `com.ragcapstone`;
  - `RequestIdFilter`, `AppError` / `NotFoundError` / `ValidationError` and the error-envelope advice;
  - Testcontainers on the pinned `pgvector/pgvector` image.
- **TKT-3** (`docs/specs/TKT-3-embed-store-ingest-design.md` and its plan):
  - `documents`: `id`, unique `name`, `media_type`, `chunk_count`, `last_ingested_at`, …;
  - `document_chunks`: its generated `document_id` has an FK to `documents(id) ON DELETE CASCADE`;
  - `quarantined_chunks`: `document_id` references `documents(id) ON DELETE SET NULL`;
  - `DocumentEntity` / `DocumentRepository`;
  - `IngestAuthFilter` + `RateLimiter` on `/api/ingest` (10 per minute per IP and per key), `IngestProperties` and `MissingApiKeyFailureAnalyzer`;
  - the MCP tool `inspect_chunks` and the test `FakeEmbeddingModel`.

TKT-4's search reads `document_chunks` joined to `documents`, and no retrieval results are cached, so rows that are gone can't be retrieved (AC3; RAG-19 doesn't apply). TKT-6 doesn't depend on TKT-4 or TKT-5.

RagCapstone's snapshot for this ticket holds only a README. `/develop` for TKT-6 can only start once TKT-1, TKT-2 and TKT-3 are merged; the base check in `/plan` brings this ticket onto that `main`. If TKT-3's design changes, this one needs a revision.

TKT-5, being designed at the same time, extends the same auth filter for `/api/query`. Whichever ticket merges second adds its route to the route table below (the base check in `/plan` shows it).

## Repos

| Order | Repo | What changes | Stack |
|---|---|---|---|
| 1 | RagCapstone | New `documents` feature: `DocumentController`, `DocumentService`, `DocumentDtos`. TKT-3's `IngestAuthFilter` is generalised into `ApiKeyAuthFilter` with a route table (`ApiAuthProperties`). New `rag.documents` config, tests, README section. Carries this design and the plan. No migration. | `.` → Spring Boot |

SampleRepoAIDLC_FE is untouched: it is an unrelated Angular habit-tracker frontend, and the ticket asks for one backend repository and no UI.

## Decisions made during design

| # | Decision | Chosen | Why |
|---|---|---|---|
| 1 | Repos touched | RagCapstone only | Human accepted the scope check; one backend repository. |
| 2 | Stack | `backend/java/springboot` at `.`, on TKT-1's versions | Chosen in the stack step. The ticket's Java 21 / Spring Boot 3 override SPRING-01, as in TKT-1 to TKT-5. |
| 3 | Authentication (API-01, API-05) | `X-API-Key` checked against `RAG_API_KEY` on both endpoints, the same key as ingest. **No separate delete permission: a deliberate, human-approved deviation from API-05** | Human's choice. Single user, and the ticket leaves login and roles out of scope. |
| 4 | How auth is wired | TKT-3's `IngestAuthFilter` becomes `web/ApiKeyAuthFilter` with a route table. Each route has its own per-IP and per-key `RateLimiter`. Registered once, for every route's paths | Human's choice over a second registration of the old filter. One filter, honest naming. |
| 5 | Rate limit (API-35, `[design decision]`) | 60 requests per minute per IP and per API key, shared by GET and DELETE; ingest keeps 10 | Human's choice; no org starting point. Enough to page through 500 documents. |
| 6 | Delete type | **Hard delete: a deliberate, human-approved override of the database conventions' soft-delete rule** | Human's choice. Matches AC2's "removed" and removes the text and embeddings at once. |
| 7 | Held-back chunks | Deleted in the same transaction as the document | Human's choice. Otherwise TKT-3's `ON DELETE SET NULL` would keep the text for 30 days. |
| 8 | Delete transaction | Lock the `documents` row (`FOR UPDATE`), delete its `quarantined_chunks`, delete the `documents` row (`document_chunks` cascade), in one `@Transactional` unit with timeout `rag.documents.transaction-timeout` (30 s) | AC2. The row lock serializes against a re-upload of the same name; any failure rolls back. |
| 9 | Delete responses | `204` on success; `404 NOT_FOUND` for an unknown or already-deleted ID; `400 VALIDATION_ERROR` for a malformed UUID | API conventions (DELETE → 204) and AC4. |
| 10 | List shape | Paginated (`page` ≥ 1, default 1; `pageSize` 1–100, default 20), newest first (`last_ingested_at DESC, id ASC`). Fields `id`, `name`, `type` (= `media_type`), `chunkCount` (= stored searchable chunks), `ingestedAt` (= `last_ingested_at`, the current version's upload time) | API conventions (pagination for lists that can exceed 50; library holds up to 500). The field mapping is the agent's call. |
| 11 | Schema | No new table or migration | Everything needed is in TKT-3's tables. |
| 12 | Delete record | One INFO log line per delete (request ID, document ID, chunk counts); no new audit table | Agent's call. Business event per the logging conventions; no name or content (DATA-33). |

## Interfaces

RagCapstone is the only touched repo; there is no interface between repos.

**Uses (unchanged, from TKT-1):** `RequestIdFilter`, `NotFoundError`, `ValidationError`, the error-envelope advice.

**Uses (from TKT-3):**
- the `documents`, `document_chunks` and `quarantined_chunks` tables and their FKs, unchanged;
- `DocumentRepository` / `DocumentEntity`, unchanged;
- `RateLimiter`, unchanged;
- `IngestAuthFilter`, renamed and generalised below.

### Auth filter (changes TKT-3's code)

- `web/ApiKeyAuthFilter` keeps TKT-3's checks, in TKT-3's order:
  1. per-IP limit on the connection address (`X-Forwarded-For` ignored, API-37);
  2. `X-API-Key` compared in constant time with `RAG_API_KEY` (missing, empty or wrong: the same `401 AUTHENTICATION_REQUIRED` message);
  3. per-key limit.

  Breaches get `429 RATE_LIMITED` with `Retry-After`. It never reads the body. The route is chosen from the request path. A path the filter sees but no route matches is rejected with `401` (fail closed).
- `config/ApiAuthProperties`, `@Validated`:
  ```yaml
  rag:
    api-auth:
      api-key: ${RAG_API_KEY:}           # moved from rag.ingest.api-key; @NotBlank, at least 32 characters
      rate-limit-max-identities: 10000   # moved from rag.ingest
      routes:
        ingest:
          paths: [/api/ingest, /api/ingest/*]
          rate-limit-per-minute: 10      # moved from rag.ingest.rate-limit-per-minute
        documents:
          paths: [/api/documents, /api/documents/*]
          rate-limit-per-minute: 60
    documents:
      transaction-timeout: 30s
  ```
- The filter is registered once, for all route paths, after `RequestIdFilter`, in the `!mcp` profile. `MissingApiKeyFailureAnalyzer` and its message stay as they are. `.env.example` and `.mcp.json` don't change: `RAG_API_KEY` is still the variable.

### `documents/` package

- `DocumentController` handles HTTP only.
- `DocumentService` has no web types:
  - `DocumentPage list(int page, int pageSize)`. One query selecting named columns, `ORDER BY last_ingested_at DESC, id ASC LIMIT ? OFFSET ?`, plus `count`. A page past the end returns an empty list with the real totals.
  - `void delete(UUID id)`. Throws `NotFoundError("Document not found.")` when no row exists. All SQL is parameterized.
- `DocumentDtos`: `DocumentSummary(UUID id, String name, String type, int chunkCount, Instant ingestedAt)`, `DocumentPage(List<DocumentSummary> items, int page, int pageSize, long totalItems, int totalPages)`.
- `config/DocumentsProperties`: `rag.documents.transaction-timeout`, a positive `Duration`.

### HTTP: `GET http://127.0.0.1:8080/api/documents?page=1&pageSize=20`

- Header `X-API-Key: <RAG_API_KEY>`. Both query parameters are optional.
- `200 OK`:
  ```json
  {
    "data": [
      { "id": "3f2b…-uuid", "name": "handbook.pdf", "type": "application/pdf", "chunkCount": 42, "ingestedAt": "2026-12-28T06:00:00Z" }
    ],
    "meta": { "requestId": "uuid" },
    "pagination": { "page": 1, "pageSize": 20, "totalItems": 3, "totalPages": 1 }
  }
  ```
  Only these five fields per document (API-26). `ingestedAt` is ISO 8601 UTC. With no documents, `data` is `[]`, `totalItems` is `0` and `totalPages` is `0`.

### HTTP: `DELETE http://127.0.0.1:8080/api/documents/{id}`

- Header `X-API-Key: <RAG_API_KEY>`. `{id}` is a UUID.
- `204 No Content`, empty body, with the `X-Request-Id` header.
- Effect, in one transaction:
  - the `documents` row is gone;
  - every `document_chunks` row whose `document_id` is `{id}` is gone, through the cascade;
  - every `quarantined_chunks` row whose `document_id` is `{id}` is gone.

  `ingestion_audit_records` are kept; they hold the ID but no name and no content, and TKT-3's 90-day cleanup removes them.

### Errors (both endpoints, org envelope)

| Status | Code | When |
|---|---|---|
| 400 | `VALIDATION_ERROR` | `page` < 1, `pageSize` outside 1–100, a non-integer value, malformed `{id}` |
| 401 | `AUTHENTICATION_REQUIRED` | `X-API-Key` missing or wrong (same message for both) |
| 404 | `NOT_FOUND` | DELETE of an unknown or already-deleted ID; message "Document not found." |
| 429 | `RATE_LIMITED` | over 60 per minute for the IP or the key; `Retry-After` header |
| 500 | `INTERNAL_ERROR` | database failure or transaction timeout; generic message; nothing is deleted |

The plan confirms TKT-1's advice maps a path-variable or parameter type mismatch to 400, and adds the mapping if not (SPRING-06: a client error never returns 500).

### Effects on other features

- TKT-3's `inspect_chunks` returns `found: false` for a deleted ID.
- TKT-3's reserved smoke-test document can be deleted; the next `run_ingestion_test` uploads it again.
- TKT-4's search can't return a deleted document's chunks, because the rows no longer exist.

### Error handling and sensitive data

- Errors are caught at the boundaries: the filter writes 401 and 429, and the advice maps the rest. The service throws only the typed errors above and lets database errors bubble up.
- 4xx are logged at WARN (request ID, code). A 500 is logged at ERROR, with request ID, document ID and exception class, never a message that could carry data.
- A delete logs one INFO line: request ID, document ID, stored and held-back chunk counts.
- Never logged: document names, chunk or quarantined text, `X-API-Key` / `RAG_API_KEY` values (DATA-33).
- DATA-02/03: nothing new is stored. The list returns file names (which may contain personal data) only to callers with the key. A delete removes the document's text and embeddings immediately.

## Testing

### RagCapstone

Testcontainers on TKT-1's pinned `pgvector/pgvector` image, TKT-3's `FakeEmbeddingModel` (deterministic, 768 dimensions), and an injected clock with no sleeps. No test calls Gemini or any external service. Fixtures use obviously fake data (DATA-37/38). `./mvnw verify` and `./mvnw spotless:check` must pass.

- **AC1 (list):**
  - three ingested documents → `200`, newest first, each item has exactly `id`, `name`, `type`, `chunkCount`, `ingestedAt`, matching its `documents` row;
  - 25 documents, `pageSize=10&page=3` → 5 items and `pagination` `{3, 10, 25, 3}`;
  - an empty library → `data: []`, `totalItems: 0`;
  - `page=0`, `pageSize=0`, `pageSize=101` and `page=abc` → `400 VALIDATION_ERROR`.
- **AC2 (delete, one transaction):**
  - ingest a document with one held-back chunk, then DELETE → `204`; zero rows for that ID in `documents`, `document_chunks` and `quarantined_chunks`; another document's rows unchanged;
  - with a failure injected after the held-back chunks are deleted and before the `documents` row goes → `500`, and every row of that document is still there.
- **AC3 (no longer used):** after a delete:
  - a cosine-distance query on `document_chunks`, using the exact embedding one of its chunks had, returns no row with that `document_id`;
  - `GET /api/documents` no longer lists it;
  - `inspect_chunks` returns `found: false`.

  Tested at the store level, so it doesn't wait on TKT-4 or TKT-5.
- **AC4 (unknown ID):** random UUID → `404 NOT_FOUND` in the envelope; malformed ID → `400`; deleting the same document twice → `204` then `404`.
- **Auth and limits:**
  - missing or wrong key → `401` with the same message on both endpoints;
  - the 61st request in a minute from one IP or one key → `429` with `Retry-After`;
  - document calls don't use up the upload allowance, and uploads don't use up the document allowance;
  - an unmatched path reaching the filter → `401`;
  - TKT-3's auth tests, renamed for `ApiKeyAuthFilter`, still pass;
  - startup without, or with a short, `RAG_API_KEY` still fails naming it.
- **Concurrency:** a DELETE racing a re-upload of the same name ends in one consistent state, either no document or the new document with all its chunks. No `document_chunks` row ever points at a missing document. Two concurrent DELETEs of one ID → one `204`, one `404`.
- **Logs:** a log-capture test over list and delete (success, 404, 500) finds no document name, no chunk or quarantined text, and no API key.
- **README:** a "Listing and deleting documents" section, with `curl` examples for both endpoints, the 60-per-minute limit, and a note that deleting is permanent and also removes held-back pieces.

## Out of scope

- Updating or renaming documents (re-upload under the same name replaces, per TKT-3).
- Login, user roles, a separate admin key, per-user document ownership.
- Restoring deleted documents, soft delete, a recycle bin.
- Reviewing or releasing held-back pieces.
- Filtering or sorting options on the list beyond pagination.
- A UI; any change to SampleRepoAIDLC_FE.
- Changes to retrieval (TKT-4) or answering (TKT-5).
