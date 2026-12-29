# TKT-6 List and Delete Documents Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add `GET /api/documents` (paginated, newest first) and `DELETE /api/documents/{id}` (permanent, all-or-nothing delete of a document, its chunks and its held-back chunks) to RagCapstone, behind the same `X-API-Key` as ingest, with TKT-3's auth filter generalised into a per-route `ApiKeyAuthFilter`.

**Architecture:** One new feature package `com.ragcapstone.documents` in the Spring Boot app: `DocumentController` (HTTP only) calls `DocumentService` (no web types), which uses `DocumentStore` (parameterized SQL through `JdbcClient` on TKT-3's `documents`, `document_chunks` and `quarantined_chunks` tables). A delete runs in one `TransactionTemplate` unit: lock the `documents` row (`FOR UPDATE`), delete its `quarantined_chunks`, delete the `documents` row (`document_chunks` cascade). TKT-3's `IngestAuthFilter` becomes `web/ApiKeyAuthFilter`, registered once, with a route table (`rag.api-auth.routes`) that gives each route its own per-IP and per-key `RateLimiter`. No migration.

**Tech Stack:** Java 21, Maven wrapper, Spring Boot 3.5.x, Spring Data JPA and `JdbcClient`, Flyway (no new migration), PostgreSQL 17 + pgvector, Testcontainers, JUnit 5, Spotless (google-java-format). No new dependency.

**Spec:** `docs/specs/TKT-6-list-delete-documents-design.md` (approved at commit `cd1a5c1944b9b542f2a0636901269606037bd1be`). Ticket: `tickets/TKT-6.md`. Builds on `docs/specs/TKT-1-project-foundation-design.md` (merged) and TKT-3's design and plan, `docs/specs/TKT-3-embed-store-ingest-design.md` and `docs/plans/TKT-3-embed-store-ingest-plan.md` (on branch `feature/TKT-3-embed-store-ingest-documents`, not merged when this plan was written). Class names from TKT-3 below come from that plan; the merged code wins wherever it differs.

## Global Constraints

Every task's requirements include these. Values are copied from the ticket, the design and the ADR.

- Java 21, Maven through the committed wrapper (`./mvnw`; `.\mvnw.cmd` on Windows), Spring Boot 3.5.x, as set by TKT-1. The ticket's Java 21 / Spring Boot 3 overrides the Spring Boot stack guide's SPRING-01; every other `SPRING-*` rule applies (package by feature, constructor injection only, `@ConfigurationProperties` records marked `@Validated`, records for every response, one `@RestControllerAdvice`, a client error never returns 500, JUnit 5 with one test per acceptance criterion, `./mvnw verify` and `./mvnw spotless:check` before a PR).
- Base package `com.ragcapstone`; the feature is `com.ragcapstone.documents`; typed config in `config/`, filter and limiter in `web/`, errors in `error/`. Controllers are HTTP only; services use no web types. One backend repository; no change to SampleRepoAIDLC_FE.
- `GET /api/documents?page=&pageSize=`: `page` >= 1 (default 1), `pageSize` 1-100 (default 20), newest first (`last_ingested_at DESC, id ASC`), exactly the fields `id`, `name`, `type` (= `media_type`), `chunkCount` (= `documents.chunk_count`), `ingestedAt` (= `last_ingested_at`, ISO 8601 UTC). A page past the end returns an empty list with the real totals; an empty library returns `data: []`, `totalItems: 0`, `totalPages: 0`.
- `DELETE /api/documents/{id}`: hard delete (human-approved override of the database soft-delete convention). In one transaction with timeout `rag.documents.transaction-timeout` (30 s): `SELECT ... FOR UPDATE` on the `documents` row, delete the document's `quarantined_chunks`, delete the `documents` row (`document_chunks` cascade). `204` with an empty body; `404 NOT_FOUND` "Document not found." for an unknown or already-deleted ID; `400 VALIDATION_ERROR` for a malformed UUID; any database failure or timeout rolls back and returns `500 INTERNAL_ERROR` with a generic message. `ingestion_audit_records` are kept.
- Auth: `X-API-Key` against `RAG_API_KEY` (the same key as ingest; no separate delete permission: a human-approved deviation from API-05). Filter order: per-IP limit on the connection address (`X-Forwarded-For` ignored, API-37), then the key (missing, empty or wrong: the same `401 AUTHENTICATION_REQUIRED` message), then the per-key limit. `429 RATE_LIMITED` with `Retry-After`. A path the filter sees but no route matches is rejected with `401` (fail closed). The filter never reads the body.
- Rate limits (API-35): 60 requests per minute per IP and per API key, shared by GET and DELETE and counted separately from uploads; ingest keeps 10 per minute. Config: `rag.api-auth.api-key` (`${RAG_API_KEY:}`, `@NotBlank`, at least 32 characters), `rag.api-auth.rate-limit-max-identities: 10000`, routes `ingest` (paths `/api/ingest`, `/api/ingest/*`, 10) and `documents` (paths `/api/documents`, `/api/documents/*`, 60), `rag.documents.transaction-timeout: 30s`. `RAG_API_KEY` stays the variable; `.env.example` and `.mcp.json` do not change.
- Logs: one INFO line per delete (request ID, document ID, stored and held-back chunk counts). 4xx at WARN, 5xx at ERROR with request ID, document ID and exception class only, never an exception message. Never logged: document names, chunk or quarantined text, `X-API-Key` / `RAG_API_KEY` values (DATA-33, API-24).
- Response models expose only the explicit allowlist (API-26); all SQL is parameterized (API-14); `SELECT *` is never used.
- No test calls Gemini or any external service; tests use TKT-3's `FakeEmbeddingModel`, Testcontainers PostgreSQL (TKT-1's `PgvectorTestDatabase`), an injected clock with no sleeps, and obviously fake data (DATA-37/38).
- Code style (architecture conventions): one concept per file, functions about 30 lines or less, at most 3 method parameters (Spring constructors take their collaborators), no dead code, no empty catch blocks. Run `./mvnw -B spotless:apply` before each commit.
- Out of scope (do not add): updating or renaming documents, login, user roles, a separate admin key, soft delete, restoring documents, filtering or sorting options on the list, a UI, changes to retrieval (TKT-4) or answering (TKT-5), any migration.

Prerequisites on the machine: JDK 21, Docker (Testcontainers), `curl`. TKT-1, TKT-2 and TKT-3 must be merged on `main` (Task 1 checks and stops if not).

## Review Focus

Inputs the design implies that no acceptance criterion names. Each has a test in the task that owns the code.

1. A huge `page` (`2147483647` with `pageSize=100`): the offset is computed as a `long`, the answer is an empty page with the real totals, never a 500. Test: Task 3, `DocumentServiceTest.hugePageNumberReturnsEmptyPageWithTotals`.
2. Documents with the same `last_ingested_at`: paging by `id ASC` as the tie-break shows each document exactly once across pages. Test: Task 3, `DocumentEndpointTest.equalTimestampsPageWithoutGapsOrRepeats`.
3. A document with no chunks and no held-back chunks (`chunk_count` 0): DELETE still returns `204` and removes the row. Test: Task 4, `DocumentDeleteTest.documentWithNoChunksIsDeleted`.
4. Rejected requests (404, 400, 401) use up the same 60-per-minute allowance, so probing unknown IDs is limited too. Test: Task 5, `DocumentsAuthEndpointTest.rejectedRequestsCountTowardTheLimit`.
5. A deeper path (`/api/documents/{id}/x`) or a path variant (`;x=1`, `//`, an encoded letter) never skips the key check: the filter sees the container-normalized path and rejects what no route matches. Tests: Task 1, `ApiKeyAuthEndpointTest.deeperAndVariantPathsNeverSkipTheKeyCheck`.

## Dependency check (for the PR description's "New dependencies" section)

This plan adds no package: `JdbcClient`, `TransactionTemplate`, `PathPattern`, Spring Web and the test libraries are already dependencies (TKT-1, TKT-3). If a step seems to need one, stop and raise it instead of adding it (OSS-14).

## Planning decisions (the design leaves these to the plan; none changes the design)

- **Transaction.** The design says `@Transactional` with a timeout property. `@Transactional(timeout=...)` cannot take a `Duration`, so `DocumentService` uses a `TransactionTemplate` whose timeout is `rag.documents.transaction-timeout` in whole seconds, as TKT-3's `VectorStoreService` does. Still one transaction.
- **SQL lives in `DocumentStore`**, a small `@Component` in `documents/` that `DocumentService` calls (page, count, lock, delete quarantined, delete document). The service keeps the flow and the typed errors; the split lets a test make one statement fail after the held-back chunks are deleted, without a database trigger.
- **Validation at the boundary.** `PageParams.of(page, pageSize)` throws `ValidationError`; the controller calls it, the service trusts its input.
- **500 handling.** TKT-1's advice logs the whole exception, whose message can carry data (a database error can quote a value). The controller therefore turns a non-`AppError` failure into `UnexpectedFailureError` (fixed message, no cause) after logging the document ID and exception class, so nothing else is written.
- **Malformed parameters.** TKT-1's advice maps a path-variable or parameter type mismatch to 400 with code `BAD_REQUEST`. The design wants `VALIDATION_ERROR` (checked in Task 2), so Task 2 overrides `handleTypeMismatch`.
- **`MissingApiKeyFailureAnalyzer`.** Its message stays; only the binding name it reacts to changes from `rag.ingest` to `rag.api-auth`, because the property moved. Without that, startup without `RAG_API_KEY` would stop naming the variable.
- **TKT-3's schema fallback.** If TKT-3 had to drop the `document_chunks` FK (its Task 2 fallback), `DocumentStore.deleteDocument` also deletes the chunks explicitly (Task 1 Step 1 checks which case applies).
- **TKT-5 overlap.** If TKT-5 merged first and already generalised the filter or added `/api/query`, Task 1 adds only the `documents` route and its tests to what is there; the merged code wins.

## Repo map

| Order | Repo | Tasks | What changes |
|---|---|---|---|
| 1 | RagCapstone | 1-6 | `ApiKeyAuthFilter` with a route table and the `rag.api-auth` config; 400 mapping for bad parameters and `rag.documents` config; `GET /api/documents`; `DELETE /api/documents/{id}`; auth, limit and log-safety tests at the endpoints; README and full verification |

## Repo 1: RagCapstone

All paths are relative to the RagCapstone repo root. Work on the ticket branch.

File map (tests mirror main under `src/test/java/com/ragcapstone/`):

```
config/{ApiAuthProperties,ApiAuthConfig}.java, IngestProperties/IngestConfig/MissingApiKeyFailureAnalyzer (edit),
web/ApiRoute.java, web/IngestAuthFilter -> ApiKeyAuthFilter, config/IngestFilterConfig (deleted), application.yml      Task 1
error/UnexpectedFailureError.java, error/GlobalExceptionHandler (edit), config/{DocumentsProperties,DocumentsConfig}.java   Task 2
documents/{PageParams,DocumentDtos,DocumentStore,DocumentService,DocumentController}.java, web/PagedApiResponse.java,
test support/{DocumentSeeder,DocumentsIntegrationTest}.java                                                    Task 3
documents/{DocumentStore,DocumentService,DocumentController} (delete)                                         Task 4
tests only (auth, limits, logs)                                                                              Task 5
README.md                                                                                                    Task 6
```

### Task 1 [RagCapstone]: Prerequisite check and the generalised `ApiKeyAuthFilter`

**Files:**
- Modify: `src/main/resources/application.yml`, `src/main/java/com/ragcapstone/config/IngestProperties.java`, `IngestConfig.java`, `MissingApiKeyFailureAnalyzer.java`
- Rename: `web/IngestAuthFilter.java` to `web/ApiKeyAuthFilter.java`; tests `IngestAuthFilterTest` to `ApiKeyAuthFilterTest`, `IngestAuthEndpointTest` to `ApiKeyAuthEndpointTest`
- Delete: `src/main/java/com/ragcapstone/config/IngestFilterConfig.java`
- Create: `config/ApiAuthProperties.java`, `config/ApiAuthConfig.java`, `web/ApiRoute.java`
- Modify (tests, TKT-1/TKT-3 support): `src/test/java/com/ragcapstone/support/AppModeIntegrationTest.java`, `ActuatorHealthDownTest.java`, `config/MissingGeminiKeyFailureAnalyzerTest.java`, `config/IngestPropertiesTest.java`, `IngestYmlTest.java`, `MissingApiKeyFailureAnalyzerTest.java`, `StartupFailureIT.java` (only where they name `rag.ingest.api-key`)
- Test: `src/test/java/com/ragcapstone/config/ApiAuthPropertiesTest.java`, `web/ApiKeyAuthFilterTest.java`, `ApiKeyAuthEndpointTest.java`

**Interfaces:**
- Consumes (TKT-3): `RateLimiter(int limitPerMinute, int maxIdentities, Clock clock)` with `Decision tryAcquire(String identity)`; `IngestProperties`; `Clock` bean; `RateLimitedError`; `ErrorResponse`; `MutableClock`, `IngestIntegrationTest`, `AppModeIntegrationTest.TEST_API_KEY` (test support).
- Produces:
  - `@ConfigurationProperties("rag.api-auth") @Validated record ApiAuthProperties(@NotBlank @Size(min = 32) String apiKey, @Positive int rateLimitMaxIdentities, @NotEmpty @Valid Map<String, Route> routes)` with nested `record Route(@NotEmpty List<@NotBlank String> paths, @Positive int rateLimitPerMinute)`.
  - `IngestProperties` loses `apiKey`, `rateLimitPerMinute` and `rateLimitMaxIdentities`; it keeps `connectorId`, `maxDocuments`, `transactionTimeout`.
  - `record ApiRoute(String name, List<PathPattern> patterns, RateLimiter ipLimiter, RateLimiter keyLimiter)` in `web/`.
  - `@Configuration @Profile("!mcp") @EnableConfigurationProperties(ApiAuthProperties.class) class ApiAuthConfig` with `@Bean List<ApiRoute> apiRoutes(ApiAuthProperties props, Clock clock)` (one `ApiRoute` per map entry, two new `RateLimiter`s each, patterns from `PathPatternParser`) and `@Bean FilterRegistrationBean<ApiKeyAuthFilter> apiKeyAuthFilterRegistration(ApiKeyAuthFilter filter, ApiAuthProperties props)`: URL patterns = every route path, order `Ordered.HIGHEST_PRECEDENCE + 10` (after `RequestIdFilter`). The filter is not also a component-scanned bean (registered once).
  - `ApiKeyAuthFilter(ApiAuthProperties props, List<ApiRoute> routes, ObjectMapper mapper)` extends `OncePerRequestFilter`: the route is the first whose pattern matches `request.getServletPath()` (container-normalized, API-10); no match: `401 AUTHENTICATION_REQUIRED`, the same fixed message, no limiter touched (fail closed). Then, as TKT-3 did: per-IP limit of that route on `request.getRemoteAddr()`; `X-API-Key` compared with `MessageDigest.isEqual` over SHA-256 digests; per-key limit of that route on the digest. Rejections are written in the org error envelope (`429` with `Retry-After`). It never reads the body, parts or parameters.
  - `MissingApiKeyFailureAnalyzer` reacts to binding name `rag.api-auth`; description and action strings unchanged.
  - Test support: `AppModeIntegrationTest` sets `rag.api-auth.api-key=<TEST_API_KEY>` instead of `rag.ingest.api-key`.

- [ ] **Step 1: Check the prerequisite.** Run `ls src/main/java/com/ragcapstone/web/IngestAuthFilter.java src/main/java/com/ragcapstone/web/RateLimiter.java src/main/java/com/ragcapstone/config/IngestProperties.java src/main/java/com/ragcapstone/ingest/DocumentRepository.java src/main/resources/db/migration/V2__create_documents.sql src/test/java/com/ragcapstone/support/FakeEmbeddingModel.java src/test/java/com/ragcapstone/support/IngestIntegrationTest.java src/test/java/com/ragcapstone/support/MutableClock.java` and `grep -n "ON DELETE CASCADE" src/main/resources/db/migration/V3__create_document_chunks.sql`. A missing file means TKT-3 is not merged: STOP and report (record the stop in `interactions`, change nothing). A missing `ON DELETE CASCADE` means TKT-3 used its schema fallback: note it, and Task 4's `deleteDocument` also deletes the chunks explicitly. Read the merged `IngestAuthFilter`, `IngestConfig`, `IngestFilterConfig`, `MissingApiKeyFailureAnalyzer` and the auth tests: later steps assume TKT-3's plan, and a difference in the merged code wins. If an `ApiKeyAuthFilter` or `rag.api-auth` already exists (TKT-5 merged first), skip creating it: add only the `documents` route and the tests below that it lacks.
- [ ] **Step 2: Write the failing tests.**

```java
// ApiAuthPropertiesTest (ApplicationContextRunner + ApiAuthConfig)
@Test void defaultsBind()                         // 40-char key, rateLimitMaxIdentities 10000, routes ingest (2 paths, 10) and documents (2 paths, 60)
@Test void blankOrShortKeyFailsNamingTheProperty() // "" and 31 chars: startup fails, the failure names "rag.api-auth"
@Test void invalidValuesFail()                    // rate-limit 0, max-identities 0, empty routes, empty paths
// IngestPropertiesTest / IngestYmlTest / MissingApiKeyFailureAnalyzerTest: the key assertions move to rag.api-auth; IngestProperties no longer has the three fields
@Test void apiKeyHasNoFallbackExceptEmpty()       // application.yml text has "${RAG_API_KEY:}" for rag.api-auth.api-key and rag.mcp.api-key only
@Test void documentedRoutesArePresent()           // yml: routes ingest 10 and documents 60 with their paths; rag.ingest has no api-key line
// ApiKeyAuthFilterTest (TKT-3's cases, now built with two routes; no Spring context)
@Test void missingEmptyAndWrongKeysGetTheSame401()   // on both routes: identical body, code AUTHENTICATION_REQUIRED, key text never in the body
@Test void unmatchedPathGets401AndTouchesNoLimiter() // "/api/other" with a valid key -> 401, same body; limiter counters unchanged
@Test void eachRouteHasItsOwnAllowance()             // 10 ingest requests then the 11th -> 429; documents requests from the same IP and key still pass (to 60); the 61st documents request -> 429 with Retry-After
@Test void limitsApplyPerIpAndPerKeyAcrossRoutes()   // 61 documents requests with the valid key from 61 remote addresses -> the 61st is 429 (key limit); X-Forwarded-For varied does not help
@Test void rejectionHappensBeforeTheBodyIsRead()     // getInputStream/getParts/getParameterMap never invoked on 401 and 429
// ApiKeyAuthEndpointTest extends IngestIntegrationTest
@Test void ingestStillRejectsWithoutKeyAndHonoursItsLimit() // TKT-3's endpoint cases, unchanged
@Test void deeperAndVariantPathsNeverSkipTheKeyCheck()      // Review Focus 5: no header on "/api/documents/x/y", "/api/documents;x=1", "/api//documents", "/api/%64ocuments" -> never 2xx; "/api/documents/x/y" -> 401
```

  Rename every `IngestAuthFilter` mention in TKT-3's tests; give `MissingGeminiKeyFailureAnalyzerTest`, `ActuatorHealthDownTest` and `AppModeIntegrationTest` `rag.api-auth.api-key` in place of `rag.ingest.api-key`.
- [ ] **Step 3: Run to verify they fail.** `./mvnw -B test -Dtest='ApiAuthPropertiesTest,ApiKeyAuthFilterTest,IngestYmlTest'` Expected: FAIL (classes and keys do not exist).
- [ ] **Step 4: Implement** per Interfaces. `application.yml`: replace `rag.ingest.api-key`, `rate-limit-per-minute` and `rate-limit-max-identities` with the `rag.api-auth` block of Global Constraints; keep `rag.mcp.api-key: ${RAG_API_KEY:}`. The filter's 401 text stays a constant; nothing the client sent is echoed. Use `git mv` for the renames so history follows.
- [ ] **Step 5: Run.** `./mvnw -B test -Dtest='ApiAuthPropertiesTest,ApiKeyAuthFilterTest,ApiKeyAuthEndpointTest,IngestYmlTest,IngestPropertiesTest,MissingApiKeyFailureAnalyzerTest'` Expected: PASS. Then `./mvnw -B test` Expected: all TKT-1 to TKT-3 tests still green (`IngestEndpointTest` included). Then `./mvnw -B verify -Dtest=NoSuchTest -Dsurefire.failIfNoSpecifiedTests=false -Dit.test='StartupFailureIT' -Dspotless.check.skip=true` Expected: PASS (startup without or with a short `RAG_API_KEY` still names it).
- [ ] **Step 6: Commit.**

```bash
git add src/main src/test
git commit -m "refactor(web): generalise the ingest auth filter into ApiKeyAuthFilter with a per-route table"
```

### Task 2 [RagCapstone]: Bad-parameter mapping, `UnexpectedFailureError` and `rag.documents` config

**Files:**
- Modify: `src/main/java/com/ragcapstone/error/GlobalExceptionHandler.java`, `src/main/resources/application.yml`
- Create: `src/main/java/com/ragcapstone/error/UnexpectedFailureError.java`, `src/main/java/com/ragcapstone/config/DocumentsProperties.java`, `DocumentsConfig.java`
- Test: `src/test/java/com/ragcapstone/error/DocumentErrorMappingTest.java`, `src/test/java/com/ragcapstone/config/DocumentsPropertiesTest.java`

**Interfaces:**
- Consumes: `AppError`, `ErrorResponse`, `FieldIssue`, `RequestIdFilter.MDC_KEY` (TKT-1).
- Produces:
  - `UnexpectedFailureError extends AppError`: `500`, code `INTERNAL_ERROR`, fixed message `"An unexpected error occurred."`, no cause, constructor takes no arguments.
  - `GlobalExceptionHandler` override of `handleTypeMismatch(TypeMismatchException, HttpHeaders, HttpStatusCode, WebRequest)`: `400 VALIDATION_ERROR`, message `"The request is not valid."`, one `FieldIssue(<parameter name>, "Invalid value.")` (the name from `MethodArgumentTypeMismatchException.getName()`, else `getPropertyName()`); the rejected value is never echoed.
  - `@ConfigurationProperties("rag.documents") @Validated record DocumentsProperties(@NotNull Duration transactionTimeout)` with `@AssertTrue isTransactionTimeoutPositive()`; `@Configuration @Profile("!mcp") @EnableConfigurationProperties(DocumentsProperties.class) class DocumentsConfig`.

- [ ] **Step 1: Write the failing tests.**

```java
// DocumentErrorMappingTest (@WebMvcTest-style slice with a throwaway controller taking @RequestParam int and @PathVariable UUID)
@Test void nonIntegerParameterGets400ValidationError()   // "page=abc" -> 400, code VALIDATION_ERROR, details [{field "page"}], body never contains "abc"
@Test void malformedPathUuidGets400ValidationError()     // "/x/not-a-uuid" -> 400 VALIDATION_ERROR, details field "id"
@Test void unexpectedFailureErrorIsAGenericEnvelope500() // thrown -> 500 INTERNAL_ERROR, message "An unexpected error occurred.", meta.requestId set
// DocumentsPropertiesTest (ApplicationContextRunner + DocumentsConfig)
@Test void defaultsBind()                                // yml value 30s -> Duration 30s
@Test void zeroOrNegativeTimeoutFails()                  // "0s" and "-1s" fail binding naming rag.documents
```

- [ ] **Step 2: Run to verify they fail.** `./mvnw -B test -Dtest='DocumentErrorMappingTest,DocumentsPropertiesTest'` Expected: FAIL.
- [ ] **Step 3: Implement** per Interfaces; add `rag.documents.transaction-timeout: 30s` to `application.yml`. Keep the handler's logging as it is (4xx at WARN with the exception class, 5xx at ERROR).
- [ ] **Step 4: Run.** Same command, Expected: PASS; then `./mvnw -B test` Expected: green (TKT-1's handler tests still pass).
- [ ] **Step 5: Commit.** `git add src/main src/test && git commit -m "feat(error): map bad parameters to VALIDATION_ERROR and add documents config"`

### Task 3 [RagCapstone]: `GET /api/documents`

**Files:**
- Create: `src/main/java/com/ragcapstone/documents/PageParams.java`, `DocumentDtos.java`, `DocumentStore.java`, `DocumentService.java`, `DocumentController.java`, `src/main/java/com/ragcapstone/web/PagedApiResponse.java`
- Create (test support): `src/test/java/com/ragcapstone/support/DocumentSeeder.java`, `DocumentsIntegrationTest.java`
- Test: `src/test/java/com/ragcapstone/documents/PageParamsTest.java`, `DocumentServiceTest.java`, `DocumentEndpointTest.java`

**Interfaces:**
- Consumes: `JdbcClient`, `ValidationError`, `ErrorResponse.Meta`, `RequestIdFilter.MDC_KEY`, `UnexpectedFailureError` (Task 2); TKT-3 test support `IngestIntegrationTest`, `FakeEmbeddingModel`, `MutableClock`; the tables `documents`, `document_chunks`, `quarantined_chunks`, `ingestion_audit_records` (TKT-3).
- Produces:
  - `record PageParams(int page, int pageSize)` with `static PageParams of(int page, int pageSize)` (`ValidationError` "page must be at least 1." / "pageSize must be between 1 and 100." with the limits as named constants) and `long offset()` (`(long) (page - 1) * pageSize`).
  - `record DocumentDtos.DocumentSummary(UUID id, String name, String type, int chunkCount, Instant ingestedAt)` and `record DocumentDtos.DocumentPage(List<DocumentSummary> items, int page, int pageSize, long totalItems, int totalPages)`.
  - `record PagedApiResponse<T>(List<T> data, Meta meta, Pagination pagination)` with nested `record Pagination(int page, int pageSize, long totalItems, int totalPages)` (check TKT-3's `web/ApiResponse` first and reuse its `Meta`).
  - `@Component @Profile("!mcp") DocumentStore(JdbcClient jdbc)`: `List<DocumentSummary> page(PageParams params)` (named columns, `ORDER BY last_ingested_at DESC, id ASC LIMIT :limit OFFSET :offset`); `long countDocuments()`.
  - `@Service @Profile("!mcp") DocumentService(DocumentStore store)`: `DocumentPage list(PageParams params)`; `totalPages = ceil(totalItems / pageSize)`, `0` when empty.
  - `@RestController @Profile("!mcp") DocumentController(DocumentService service)`: `@GetMapping("/api/documents")` with `@RequestParam(defaultValue = "1") int page`, `@RequestParam(defaultValue = "20") int pageSize`; calls `PageParams.of`, maps to `PagedApiResponse` with `meta.requestId` from the MDC; a non-`AppError` failure is logged at ERROR (exception class only) and rethrown as `UnexpectedFailureError`.
  - Test support: `DocumentSeeder(JdbcClient jdbc, EmbeddingModel embeddings)` with `SeededDocument seed(String name, String mediaType, int chunkCount, int quarantinedCount, Instant ingestedAt)` inserting a `documents` row, `chunkCount` `document_chunks` rows (embedding from `embeddings.embed(text)`, metadata `{"documentId": "<id>", "chunkIndex": n}` through `?::jsonb`), and, when `quarantinedCount` > 0, one `ingestion_audit_records` row plus that many `quarantined_chunks` rows, filling every NOT NULL column of the merged V2-V5 migrations; `record SeededDocument(UUID id, String name, List<String> chunkTexts)`. `abstract class DocumentsIntegrationTest extends IngestIntegrationTest` imports a `@Primary MutableClock` test configuration, advances it by 61 seconds in `@BeforeEach` (every fixed rate-limit window starts fresh, no sleep), truncates the four tables, and exposes `jdbc`, `seeder`, `clock` and a `get(String path)` / `delete(String path)` helper that sends `X-API-Key: <TEST_API_KEY>`.

- [ ] **Step 1: Write the failing tests.**

```java
// PageParamsTest
@Test void defaultsAndLimitsAreAccepted()        // (1,20), (1,1), (1,100), (5,100) ok; offset of (3,10) is 20
@Test void outOfRangeValuesAreRejected()         // page 0 and -1, pageSize 0 and 101 -> ValidationError
@Test void offsetDoesNotOverflow()               // (Integer.MAX_VALUE, 100).offset() == 214748364600L
// DocumentServiceTest extends DocumentsIntegrationTest (service called directly)
@Test void totalPagesRoundsUp()                  // 25 documents, pageSize 10 -> totalItems 25, totalPages 3
@Test void emptyLibraryHasZeroTotals()           // items [], totalItems 0, totalPages 0
@Test void hugePageNumberReturnsEmptyPageWithTotals() // Review Focus 1: 3 documents, page Integer.MAX_VALUE, pageSize 100 -> items [], totalItems 3, totalPages 1
// DocumentEndpointTest extends DocumentsIntegrationTest
@Test void listsNewestFirstWithExactlyTheFiveFields() // AC1: three seeded documents (distinct names, types, chunk counts, times) -> 200; order newest first;
                                                 // each item's key set is exactly id, name, type, chunkCount, ingestedAt, values equal its documents row; ingestedAt parses as ISO 8601 UTC;
                                                 // meta.requestId equals the X-Request-Id header; pagination {1, 20, 3, 1}
@Test void paginationMatchesTheDesignExample()   // 25 documents, pageSize=10&page=3 -> 5 items, pagination {3, 10, 25, 3}
@Test void emptyLibraryReturnsAnEmptyList()      // data [], pagination {1, 20, 0, 0}
@Test void equalTimestampsPageWithoutGapsOrRepeats() // Review Focus 2: 25 documents with one last_ingested_at; pages 1-3 of 10 together contain every id exactly once, in id order within the tie
@Test void invalidPagingGets400()                // page=0, pageSize=0, pageSize=101, page=abc, pageSize=1.5 -> 400 VALIDATION_ERROR
```

- [ ] **Step 2: Run to verify they fail.** `./mvnw -B test -Dtest='PageParamsTest,DocumentServiceTest,DocumentEndpointTest'` Expected: FAIL (classes do not exist).
- [ ] **Step 3: Implement** per Interfaces. The list query selects named columns only and counts with a second parameterized query (never `SELECT *`, never string-built SQL).
- [ ] **Step 4: Run.** Same command, Expected: PASS.
- [ ] **Step 5: Commit.** `git add src/main src/test && git commit -m "feat(documents): add GET /api/documents with pagination"`

### Task 4 [RagCapstone]: `DELETE /api/documents/{id}`

**Files:**
- Modify: `src/main/java/com/ragcapstone/documents/DocumentStore.java`, `DocumentService.java`, `DocumentController.java`
- Test: `src/test/java/com/ragcapstone/documents/DocumentDeleteTest.java`, `DocumentDeleteConcurrencyTest.java`

**Interfaces:**
- Consumes: Task 3's classes; `DocumentsProperties` (Task 2); `PlatformTransactionManager`; `NotFoundError`; TKT-3's upload path for one test (the PDF helper pattern of its `IngestEndpointTest`, `DocumentFixtures` from TKT-2).
- Produces:
  - `DocumentStore`: `Optional<LockedDocument> lockById(UUID id)` (`SELECT id, chunk_count FROM documents WHERE id = :id FOR UPDATE`), `int deleteQuarantinedChunks(UUID documentId)`, `void deleteDocument(UUID documentId)` (`DELETE FROM documents WHERE id = :id`; when Task 1 found no cascade, first `DELETE FROM document_chunks WHERE document_id = :id`), `record LockedDocument(UUID id, int chunkCount)`.
  - `DocumentService` gains the constructor parameters `PlatformTransactionManager tm` and `DocumentsProperties props` (so `DocumentService(DocumentStore store, PlatformTransactionManager tm, DocumentsProperties props)`) and `void delete(UUID id)`: one `TransactionTemplate` (timeout = `props.transactionTimeout()` in whole seconds): `lockById` (empty: `NotFoundError("Document not found.")`), `deleteQuarantinedChunks`, `deleteDocument`; after commit one INFO line `documentId`, stored chunk count, held-back chunk count. Database errors bubble up; nothing is caught here.
  - `DocumentController`: `@DeleteMapping("/api/documents/{id}")` with `@PathVariable UUID id`, `204` with an empty body; same non-`AppError` handling as Task 3, logging the document ID and exception class.

- [ ] **Step 1: Write the failing tests.**

```java
// DocumentDeleteTest extends DocumentsIntegrationTest
@Test void deleteRemovesTheDocumentItsChunksAndItsHeldBackChunks() // AC2: seed A (3 chunks, 2 quarantined) and B (2 chunks, 1 quarantined); DELETE A -> 204, empty body, X-Request-Id present;
                                                 // zero rows for A in documents, document_chunks, quarantined_chunks; B's rows and counts unchanged; ingestion_audit_records unchanged
@Test void deleteOfARealUploadWithOneHeldBackChunk() // AC2: upload a PDF with one chunk that trips TKT-3's screening (PARTIALLY_QUARANTINED, as in TKT-3's IngestServiceTest), DELETE -> 204, nothing left for that ID in the three tables
@Test void failureAfterTheHeldBackChunksRollsEverythingBack() // AC2: @MockitoSpyBean DocumentStore.deleteDocument throws a RuntimeException whose message holds the document name -> 500 INTERNAL_ERROR with the generic message;
                                                 // every row of the document (document, chunks, quarantined) is still there
@Test void timeoutRollsBack()                    // rag.documents.transaction-timeout=1s via TestPropertySource; a second connection holds SELECT ... FOR UPDATE on the row until the test releases a latch -> DELETE answers 500, rows intact after release
@Test void deletedDocumentIsNoLongerUsed()      // AC3: seed with chunk texts; before: vectorStore.similaritySearch for a chunk text returns a result with that documentId (the fake embedding is deterministic);
                                                 // after DELETE: the same search returns no result with that documentId, GET /api/documents omits it, and InspectChunksTool (built on a rag_readonly JdbcTemplate as in TKT-3's InspectChunksToolTest) returns found false
@Test void unknownIdGets404InTheEnvelope()      // AC4: random UUID -> 404 NOT_FOUND, message "Document not found.", meta.requestId set
@Test void malformedIdGets400()                  // AC4: "not-a-uuid" -> 400 VALIDATION_ERROR
@Test void deletingTwiceGives204ThenA404()       // AC4
@Test void upperCaseUuidIsTheSameDocument()      // the ID in upper case -> 204 and the row is gone
@Test void documentWithNoChunksIsDeleted()       // Review Focus 3: seed with chunkCount 0 and quarantinedCount 0 -> 204, row gone
@Test void deleteLogsOneInfoLineWithIdsAndCountsOnly(CapturedOutput out) // contains the document ID and both counts; never the document name
// DocumentDeleteConcurrencyTest extends DocumentsIntegrationTest
@Test void twoConcurrentDeletesGiveOne204AndOne404()  // two threads, one ID, started together by a latch -> exactly one of each
@Test void deleteRacingAReuploadEndsConsistent()      // 10 rounds: seed a document, then DELETE it and re-upload the same name (real upload) in two threads;
                                                 // after each round either no documents row for the name, or one row whose chunk_count equals its document_chunks rows; no document_chunks row without a documents row
```

- [ ] **Step 2: Run to verify they fail.** `./mvnw -B test -Dtest='DocumentDeleteTest,DocumentDeleteConcurrencyTest'` Expected: FAIL.
- [ ] **Step 3: Implement** per Interfaces. Lock first, so a racing re-upload (TKT-3's `upsertAndLock` takes the same row lock) serializes with the delete. All SQL is parameterized (API-14).
- [ ] **Step 4: Run.** Same command, then `./mvnw -B test -Dtest='DocumentEndpointTest,DocumentServiceTest'` Expected: PASS.
- [ ] **Step 5: Commit.** `git add src/main src/test && git commit -m "feat(documents): add DELETE /api/documents/{id} with all-or-nothing removal"`

### Task 5 [RagCapstone]: Auth, limits and log-safety at the endpoints

**Files:**
- Test: `src/test/java/com/ragcapstone/documents/DocumentsAuthEndpointTest.java`, `DocumentsNoContentInLogsTest.java`

**Interfaces:**
- Consumes: everything above; `OutputCaptureExtension`; `MutableClock` (`clock.advance(Duration)`), `DocumentsIntegrationTest`.
- Produces: tests only. If one fails, fix the production code that caused it, never the test.

- [ ] **Step 1: Write the failing tests.**

```java
// DocumentsAuthEndpointTest extends DocumentsIntegrationTest
@Test void missingOrWrongKeyGets401WithTheSameMessageOnBothEndpoints() // GET list and DELETE with no header, empty header and a wrong key -> 401 AUTHENTICATION_REQUIRED, one identical message, key text never in the body; DELETE does not remove the row
@Test void sixtyFirstRequestInAMinuteGets429()     // 60 GETs -> 200; the 61st -> 429 RATE_LIMITED with Retry-After; advance(61s) -> 200 again
@Test void getAndDeleteShareOneAllowance()         // 30 GETs plus 30 DELETEs of unknown IDs (404) -> the 61st request of either kind is 429
@Test void rejectedRequestsCountTowardTheLimit()   // Review Focus 4: 60 requests that are 404 or 400 -> the 61st is 429
@Test void documentsAndUploadsHaveSeparateAllowances() // 10 POST /api/ingest without a file (400 each) -> 11th is 429 but GET /api/documents is still 200; then after advance(61s): 60 GETs, and POST /api/ingest still reaches the controller (400, not 429)
// DocumentsNoContentInLogsTest extends DocumentsIntegrationTest, @ExtendWith(OutputCaptureExtension.class)
@Test void noNameTextOrKeyAppearsInAnyLog(CapturedOutput out)
  // seeded document named "zebra-quartz-7731.pdf" with chunk text "otter-maple-9902" and a held-back chunk text "walrus-basil-4410";
  // run GET list, DELETE success, DELETE unknown (404), DELETE with a spied store failing with a message containing the name (500), and a request with the wrong key "wrong-key-value-xyz";
  // out.getAll() contains none of the name, the three texts, TEST_API_KEY or the wrong key; it does contain the delete INFO line's document ID and the 404 and 500 statuses
```

- [ ] **Step 2: Run to verify the result.** `./mvnw -B test -Dtest='DocumentsAuthEndpointTest,DocumentsNoContentInLogsTest'` Expected: PASS if Tasks 1-4 followed the rules; a failing test names the leaking log call or the wrong limiter wiring.
- [ ] **Step 3: Fix** what the tests found, in production code only.
- [ ] **Step 4: Run.** Same command, then `./mvnw -B test` Expected: green.
- [ ] **Step 5: Commit.** `git add src/main src/test && git commit -m "test(documents): cover auth, rate limits and log safety at the endpoints"`

### Task 6 [RagCapstone]: README and full verification

**Files:**
- Modify: `README.md` (keep the existing sections, including TKT-3's "Ingesting documents")
- Test: `src/test/java/com/ragcapstone/documents/ReadmeDocumentsSectionTest.java`

**Interfaces:**
- Consumes: everything above; documents what users rely on.

- [ ] **Step 1: Write the failing test.**

```java
// ReadmeDocumentsSectionTest (plain unit test, reads README.md)
@Test void listingAndDeletingSectionDocumentsBothEndpoints() // contains the heading "Listing and deleting documents", "GET http://127.0.0.1:8080/api/documents", "DELETE http://127.0.0.1:8080/api/documents/", "X-API-Key", "60", "permanent"
```

- [ ] **Step 2: Run to verify it fails.** `./mvnw -B test -Dtest=ReadmeDocumentsSectionTest` Expected: FAIL.
- [ ] **Step 3: Write the README section** "Listing and deleting documents", short and pasteable: `curl -H "X-API-Key: $RAG_API_KEY" "http://127.0.0.1:8080/api/documents?page=1&pageSize=20"` with an example response (the five fields and `pagination`); `curl -X DELETE -H "X-API-Key: $RAG_API_KEY" http://127.0.0.1:8080/api/documents/<id>` with `204` and the `404` and `400` cases; the limit (60 list or delete requests per minute, counted together; uploads keep their own 10); a note that deleting is permanent, has no undo, and also removes held-back pieces; the reserved smoke-test document can be deleted and `run_ingestion_test` uploads it again. In the configuration table, change the `RAG_API_KEY` row's wording to cover uploads, listing and deleting.
- [ ] **Step 4: Full verification.** `./mvnw -B verify` Expected: `BUILD SUCCESS` with all surefire tests (TKT-1 to TKT-3 and TKT-6), failsafe `StartupFailureIT` and `McpServerIT` (proves the `mcp` profile still starts with the documents beans excluded), and the Spotless check passing.
- [ ] **Step 5: Manual acceptance check.** With Docker running: `docker compose up -d`, export the variables (a real `GEMINI_API_KEY` and `RAG_API_KEY`), `./mvnw spring-boot:run`, upload two small PDFs, `GET /api/documents` (both listed, newest first), `DELETE` one (expect 204), list again (one left), `DELETE` it again (404), call with a wrong key (401). Record anything that differs in the PR description. This is the one step that calls the real Gemini API.
- [ ] **Step 6: Check nothing generated or secret is staged.** `git status --short` shows no `.env`, `target/` or `logs/` entry (TKT-1's `.gitignore` covers them; no `.gitignore` change is needed). `git diff --cached | grep -i -E "api[_-]?key|password"` shows only placeholders and variable names.
- [ ] **Step 7: Commit.** `git add README.md src/test && git commit -m "docs(documents): document listing and deleting documents"`
