# TKT-10: Run the full stack with Docker Compose Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** One command (`docker compose up --build -d`) starts RagCapstone and PGVector, tests prove the stack and all four endpoints, and a recorded 10-document / 20-question check stores its metrics, so a new developer can follow the README top to bottom.

**Architecture:** A two-stage `Dockerfile` builds the jar inside Docker; `docker-compose.yml` gains an `app` service that waits for a TCP-checked `postgres`. All tests run in `./mvnw verify` without Gemini: a full-API suite, a compose stack test that drives the `docker compose` CLI, and config tests. The final check extends TKT-7's `eval/ragas_eval.py` with `--final` (20 fixed questions, 10 documents, an app-metrics snapshot) and is recorded once under `eval/final-check/`.

**Tech Stack:** Java 21, Maven wrapper, Spring Boot 3.5, JUnit 5, Testcontainers 1.21 (PGVector), Docker Compose v2, Python 3.12 (`eval/ragas_eval.py` only), GitHub Actions.

**Spec:** `docs/specs/TKT-10-full-stack-compose-design.md` (amended 2026-12-29: `rag-eval.yml`, see its Amendments section). No Project Context in RagCapstone (no `CLAUDE.md`, no `.claude/`), so the org conventions apply, and `.claude/conventions/stack/backend/java/springboot.md` is followed as guidance, as earlier tickets did.

## Global Constraints

- Java 21, Maven through `./mvnw` (`.\mvnw.cmd` on Windows), Spring Boot 3.5.x, Spring AI 1.1.x. `./mvnw verify` and `./mvnw spotless:check` must pass; run `./mvnw -q spotless:apply` before every commit that touches Java.
- No new Maven or Python dependency (OSS-14). Testcontainers is already a test dependency. Docker base images are runtimes, pinned by digest, not manifest dependencies.
- No test calls Gemini or any outside service. Every key in a test is a generated or obviously fake value.
- Secrets: `${VAR:?set VAR in .env}` in Compose, never in the image, the Dockerfile, the repo or a log (DATA-28). `.env.example` is `NAME=` with an empty value on every variable line.
- Every published port starts with `127.0.0.1:`. In the container the app binds `0.0.0.0` through `SERVER_ADDRESS`; `application.yml` keeps `server.address: 127.0.0.1`.
- Gate (TKT-7): context precision >= 0.70, faithfulness >= 0.80, all 3 unanswerable questions refused. Targets 0.75 / 0.85 are recorded as met or missed, never tuned for. Refusal sentence, exactly: `I don't have enough information to answer this.`
- Reports, logs and the recorded files hold scores, counts, ids and error codes only: never a question, answer, chunk or prompt text, a key, or an exception message.
- Python is used for `eval/ragas_eval.py` only; no pytest files. Functions about 30 lines or fewer, at most 3 parameters, no empty `catch`.
- Plan names for code owned by TKT-3 to TKT-7 and TKT-9 come from their approved plans; where the merged code differs, the merged code wins. A difference in an HTTP contract, header, refusal sentence or metric name that the design relies on means stop and report `Next: /spec TKT-10 --revise`.
- Out of scope (do not add): cloud deployment, a web UI, tuning for the targets, re-recording TKT-7's baseline, a Claude judge in the final check, MCP in Compose, a restart policy, a registry push, any change to SampleRepoAIDLC_FE.

## Review Focus

- A developer copies `.env.example` and runs `up` without filling it: Compose must stop naming a variable, and create no container. Pinned in Task 4.
- The app answers `503 DOWN`, hangs, or returns non-JSON on `/actuator/health`: the container health probe must report unhealthy, never pass. Pinned in Task 1.
- `RAG_APP_PORT` or `RAG_DB_PORT` set to a non-default value: published ports follow it and stay on `127.0.0.1`. Pinned in Tasks 2 and 4.
- During `--final` an app metric has no samples (Actuator 404) or the admin key is wrong (401): exit 2 with only the HTTP status recorded, never a partial pass. Pinned in Task 6.
- A new evaluation document that Tika can't read or TKT-2/3 screening quarantines would only fail late, after a paid Gemini run: all 10 corpus files must ingest cleanly through the real endpoint with the fake embedding model. Pinned in Task 5.

---

## Repo map

| Order | Repo | Tasks | What changes |
|---|---|---|---|
| 1 | RagCapstone | 1–9 | image and health probe (1), compose, env file, config tests (2), full-API suite (3), compose stack test (4), 4 new corpus documents and dataset items (5), `ragas_eval.py --final` (6), CI workflow amendment (7), README (8), recorded final check and its test (9) |

## Repo 1: RagCapstone

### Task 1 [RagCapstone]: Container image and health probe

**Files:**
- Create: `Dockerfile`, `.dockerignore`, `docker/healthcheck/Healthcheck.java`
- Create (tests): `src/test/java/com/ragcapstone/stack/HealthcheckProbeTest.java`, `src/test/java/com/ragcapstone/stack/StackConfigTest.java`

**Interfaces:**
- Produces: image layout `/app/app.jar` (the Spring Boot jar), `/app/probe/Healthcheck.class`; run as non-root user `app`; `EXPOSE 8080`.
- Produces: `Healthcheck` (default package): `java -cp /app/probe Healthcheck [url]`, default `http://127.0.0.1:8080/actuator/health`; exit 0 only for HTTP 200 whose body contains `"status":"UP"`; exit 1 for anything else (other status, timeout after 3 s, connection refused, unparsable body). Prints nothing that includes the body.
- Produces: `StackConfigTest` helpers `static String read(String path)` and `static Map<String, Object> yaml(String path)` (SnakeYAML, already a dependency) that Task 2 reuses.

- [ ] **Step 1: Prerequisite check.** In the workspace run `git ls-files "src/main/**/RetrievalService.java" "src/main/**/QueryService.java" "src/main/**/DocumentService.java" "src/main/**/AdminApiKeyFilter.java" "src/test/**/ScriptedChatModel.java" "src/test/**/DocumentsIntegrationTest.java" eval/ragas_eval.py eval/eval-config.yml .github/workflows/rag-eval.yml src/test/resources/eval/eval-dataset.json src/test/java/com/ragcapstone/eval/EvalCorpusBuilder.java`. Every path must list one file. A missing one means a prerequisite ticket (TKT-4 to TKT-7, TKT-9) is not merged: stop and report which, changing nothing. Then read the merged `application.yml`, `docker-compose.yml`, `README.md`, `.env.example` and the test support classes named in Tasks 3 and 4; merge `origin/main` into the branch if it moved.
- [ ] **Step 2: Write the failing tests.**

```java
// HealthcheckProbeTest: compiles docker/healthcheck/Healthcheck.java with ToolProvider.getSystemJavaCompiler()
// into a temp dir, serves a JDK com.sun.net.httpserver.HttpServer on an ephemeral port, runs the class with the
// current JVM (ProcessHandle.current().info().command()) and the server's URL as argument 0.
@Test void exitsZeroOnHttp200WithStatusUp()             // body {"status":"UP"}
@Test void exitsOneOnStatusDown503()                    // 503 {"status":"DOWN"}
@Test void exitsOneOnHttp200WithoutStatusUp()           // 200 {"status":"OUT_OF_SERVICE"} and 200 "not json"
@Test void exitsOneWhenTheServerHangs()                 // handler sleeps 6 s; process ends within 5 s with exit 1
@Test void exitsOneWhenNothingListens()                 // port with no server

// StackConfigTest (image part)
@Test void dockerfileHasTwoStagesAndAPinnedDigestEach() // two FROM lines, each matching @sha256:[0-9a-f]{64}
@Test void finalStageRunsAsNonRoot()                    // a USER line after the last FROM whose value is neither root nor 0
@Test void dockerfileCarriesNoSecretNamedEnvOrArg()     // no ENV/ARG name matching (?i).*(PASSWORD|SECRET|KEY|TOKEN).*
@Test void entrypointIsExecForm()                       // ENTRYPOINT ["java", ...]
@Test void dockerignoreKeepsSecretsAndBuildOutputOut()  // lists .env, .env.*, !.env.example, target/, .git/, logs/, eval/.venv/, *.pem, *.key
```

- [ ] **Step 3: Run** `./mvnw -q test -Dtest='HealthcheckProbeTest,StackConfigTest'`. Expected: FAIL (files missing).
- [ ] **Step 4: Implement `docker/healthcheck/Healthcheck.java`** with `java.net.http.HttpClient` (3 s connect and request timeout). Single-purpose class, no dependency.
- [ ] **Step 5: Write `Dockerfile`.**
  - Resolve the newest Temurin 21 patch tags and the digest of each multi-arch index (`docker buildx imagetools inspect eclipse-temurin:21-jdk`, or the Podman/registry equivalent), then pin `FROM eclipse-temurin:<21.x.y_z>-jdk@sha256:<digest> AS build` and `FROM eclipse-temurin:<21.x.y_z>-jre@sha256:<digest>`; keep the tag in the line for readers.
  - `build` stage: `WORKDIR /build`; copy `mvnw`, `.mvn/`, `pom.xml`; `RUN ./mvnw -B dependency:go-offline`; copy `src/` and `docker/healthcheck/`; `RUN ./mvnw -B -DskipTests package` and `RUN javac -d /probe docker/healthcheck/Healthcheck.java`.
  - `run` stage: `RUN groupadd --system app && useradd --system --gid app --no-create-home app`; `COPY --from=build /build/target/ragcapstone.jar /app/app.jar` and `COPY --from=build /probe/Healthcheck.class /app/probe/Healthcheck.class`; `USER app`; `EXPOSE 8080`; `ENTRYPOINT ["java", "-jar", "/app/app.jar"]`. No `ENV`, no `ARG`, no extra packages.
- [ ] **Step 6: Write `.dockerignore`** with the entries in the design's Components section.
- [ ] **Step 7: Run** `./mvnw -q test -Dtest='HealthcheckProbeTest,StackConfigTest'`. Expected: PASS. If a container runtime is available also run `docker build -t ragcapstone:probe .` (or `podman build`) and note the result; not a pass condition here, Task 4 proves it.
- [ ] **Step 8: Commit** `git add Dockerfile .dockerignore docker/healthcheck src/test/java/com/ragcapstone/stack` then `git commit -m "feat(docker): add two-stage image and health probe"`.

### Task 2 [RagCapstone]: Compose app service, names-only `.env.example` (AC1, AC2)

**Files:**
- Modify: `docker-compose.yml`, `.env.example`
- Test: `src/test/java/com/ragcapstone/stack/StackConfigTest.java` (extend)

**Interfaces:**
- Consumes: `StackConfigTest.read`, `StackConfigTest.yaml` (Task 1); the image layout (Task 1).
- Produces: services `postgres` and `app`; host ports `127.0.0.1:${RAG_DB_PORT:-5432}` and `127.0.0.1:${RAG_APP_PORT:-8080}`; the required variables `POSTGRES_PASSWORD`, `RAG_APP_PASSWORD`, `RAG_READONLY_PASSWORD`, `GEMINI_API_KEY`, `RAG_API_KEY`, `RAG_ADMIN_API_KEY`. `PgvectorTestDatabase` keeps reading `image: pgvector/pgvector:...` from this file, so that line stays.

- [ ] **Step 1: Write the failing tests** (extend `StackConfigTest`):

```java
@Test void everySecretIsRequiredWithAMessage()           // each of the six variables appears only as ${NAME:?...}, never ${NAME} or ${NAME:-...}
@Test void appWaitsForAHealthyDatabase()                 // app.depends_on.postgres.condition == service_healthy
@Test void postgresChecksOverTcpAsTheAppRole()           // test string contains "-h 127.0.0.1", "-U rag_app", "-d rag"; start_period present
@Test void publishedPortsFollowOverridesOnLoopbackOnly() // every ports entry starts with 127.0.0.1:${RAG_APP_PORT:-8080} or ${RAG_DB_PORT:-5432}
@Test void appGetsItsDatabaseSettingsFromCompose()       // DB_URL jdbc:postgresql://postgres:5432/rag, DB_USERNAME rag_app, DB_PASSWORD uses RAG_APP_PASSWORD, SERVER_ADDRESS 0.0.0.0
@Test void composeHasNoLiteralCredentialsAndNoRestartPolicy()
@Test void envExampleHasNamesOnly()                      // each line blank, a comment, or ^[A-Z][A-Z0-9_]*=$
@Test void envExampleListsEveryVariableTheStackReads()   // all ${VAR} in docker-compose.yml (except RAG_APP_PORT, RAG_DB_PORT), in application.yml and application-mcp.yml, plus ANTHROPIC_API_KEY, MCP_DB_USERNAME, MCP_DB_PASSWORD, DB_URL, DB_USERNAME, DB_PASSWORD
```

- [ ] **Step 2: Run** `./mvnw -q test -Dtest=StackConfigTest`. Expected: the new tests FAIL.
- [ ] **Step 3: Edit `docker-compose.yml`.** Keep `postgres`' image, environment, volumes and init mount unchanged; change only what is shown:

```yaml
services:
  postgres:
    ports:
      - "127.0.0.1:${RAG_DB_PORT:-5432}:5432"
    healthcheck:
      test: ["CMD-SHELL", "pg_isready -h 127.0.0.1 -U rag_app -d rag"]
      interval: 5s
      timeout: 5s
      retries: 10
      start_period: 30s
  app:
    build: .
    image: ragcapstone:local
    depends_on:
      postgres:
        condition: service_healthy
    ports:
      - "127.0.0.1:${RAG_APP_PORT:-8080}:8080"
    environment:
      DB_URL: jdbc:postgresql://postgres:5432/rag
      DB_USERNAME: rag_app
      DB_PASSWORD: ${RAG_APP_PASSWORD:?set RAG_APP_PASSWORD in .env}
      GEMINI_API_KEY: ${GEMINI_API_KEY:?set GEMINI_API_KEY in .env}
      RAG_API_KEY: ${RAG_API_KEY:?set RAG_API_KEY in .env}
      RAG_ADMIN_API_KEY: ${RAG_ADMIN_API_KEY:?set RAG_ADMIN_API_KEY in .env}
      SERVER_ADDRESS: 0.0.0.0
    healthcheck:
      test: ["CMD", "java", "-cp", "/app/probe", "Healthcheck"]
      interval: 10s
      timeout: 5s
      retries: 6
      start_period: 60s
```

  (the `postgres` block above is a patch to the existing one, not a replacement; keep `volumes: pgdata`.)
- [ ] **Step 4: Rewrite `.env.example`**: every variable `NAME=` with nothing after `=`, grouped with comments on what it is, who reads it (Compose, app, app on host only, MCP server, evaluation), its rules (at least 32 characters; `RAG_ADMIN_API_KEY` different from `RAG_API_KEY`) and how to make a value (`openssl rand -hex 32`, and a PowerShell equivalent). Variables: `POSTGRES_PASSWORD`, `RAG_APP_PASSWORD`, `RAG_READONLY_PASSWORD`, `GEMINI_API_KEY`, `RAG_API_KEY`, `RAG_ADMIN_API_KEY`, `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, `MCP_DB_USERNAME`, `MCP_DB_PASSWORD`, `ANTHROPIC_API_KEY`. Usual non-secret values go in comments (`jdbc:postgresql://127.0.0.1:5432/rag`, `rag_app`, `rag_readonly`). Keep every variable TKT-3, TKT-4, TKT-5, TKT-7 or TKT-9 added to the merged file; the test's "every variable the stack reads" rule shows any gap. `RAG_APP_PORT` and `RAG_DB_PORT` are not listed.
- [ ] **Step 5: Run** `./mvnw -q test -Dtest='StackConfigTest,IngestEndpointTest'`. Expected: PASS (also confirms `PgvectorTestDatabase` still finds the image line). Then grep the merged tests for `.env.example` content assertions (`git grep -n "env.example" src/test`) and fix any that expected placeholder values.
- [ ] **Step 6: Commit** `git add docker-compose.yml .env.example src/test/java/com/ragcapstone/stack` then `git commit -m "feat(compose): add app service, TCP database check and names-only env file"`.

### Task 3 [RagCapstone]: Full-API integration suite (AC4)

**Files:**
- Create (tests): `src/test/java/com/ragcapstone/api/ApiEndToEndIT.java`, `src/test/java/com/ragcapstone/api/ApiRateLimitIT.java`, `src/test/java/com/ragcapstone/api/ApiAssertions.java`

**Interfaces:**
- Consumes (merged code wins): `DocumentsIntegrationTest` (TKT-6: `jdbc`, `seeder`, `clock`, `get(String)`, `delete(String)`), `IngestIntegrationTest` and `AppModeIntegrationTest.TEST_API_KEY` (TKT-3), `QueryTestConfig` and `ScriptedChatModel` (TKT-5: `reply(String)`, `failTimes(int)`, `alwaysFail()`), `MutableClock`, `DocumentFixtures` (small PDF/TXT fixtures).
- Produces: `ApiAssertions.assertErrorEnvelope(ResponseEntity<String> r, HttpStatus status, String code)`: status and `error.code` match, `error.message` is non-blank, `meta.requestId` equals the `X-Request-Id` header, the body has no `Exception`, `at com.`, `Caused by`, the test API key or fixture text.

- [ ] **Step 1: Write `ApiEndToEndIT`** (`extends DocumentsIntegrationTest`, `@Import(QueryTestConfig.class)`, real HTTP via `rest`, header `X-API-Key: TEST_API_KEY`, one scripted reply per test). Each test calls `assertErrorEnvelope` on error responses. Names and expected results:

```java
// POST /api/ingest
@Test void ingestNewNameReturns201()                    // data.documentId, chunkCount > 0, replaced false
@Test void ingestSameNameReturns200Replaced()           // 200, replaced true, one documents row
@Test void ingestWithoutFilePartIs400()                 // VALIDATION_ERROR
@Test void ingestWithoutOrWithWrongKeyIs401()           // AUTHENTICATION_REQUIRED, both cases
@Test void ingestOverTheSizeLimitIs413()                // FILE_TOO_LARGE (property spring.servlet.multipart.max-file-size=1MB on the class)
@Test void ingestUnsupportedTypeIs415()                 // UNSUPPORTED_FILE_TYPE
@Test void ingestUnreadablePdfIs422()                   // UNREADABLE_DOCUMENT
@Test void ingestInjectionDocumentIs422Quarantined()    // DOCUMENT_QUARANTINED, using the DocumentFixtures hidden-text/injection fixture TKT-3's tests use
// POST /api/query
@Test void queryReturnsAnswerAndSources()               // after an ingest; scripted "…[Sources: 1]"; 200, data.answer, data.sources[0].documentName
@Test void queryWithNoRelevantChunksReturnsTheExactRefusal()  // empty store; data.answer equals the refusal sentence, sources []
@Test void queryWithIncludeAllChunksReturnsRetrievedChunks()
@Test void blankQuestionIs400AndUnknownFieldIs400()     // VALIDATION_ERROR / MALFORMED_REQUEST
@Test void queryWithoutKeyIs401()
@Test void instructionLikeQuestionIs422()               // QUERY_REJECTED
@Test void questionWithASecretIs422()                   // SECRET_IN_QUESTION (a generated key-shaped string)
@Test void failingGenerationIs502()                     // scripted failTimes(10): GENERATION_SERVICE_ERROR
// GET /api/documents and DELETE /api/documents/{id}
@Test void listIsPagedNewestFirst()                     // 3 seeded documents, pagination fields
@Test void emptyListIs200WithNoItems()
@Test void pageSize101Is400AndNoKeyIs401()
@Test void deleteReturns204ThenSecondDeleteIs404()
@Test void unknownIdIs404AndMalformedIdIs400AndNoKeyIs401()
// the whole flow
@Test void ingestListQueryDeleteFlow()
    // ingest A and B; list shows both; a query matching A cites A; DELETE A (204); the same query no longer
    // returns A's chunks (sources empty or only B); list shows only B
```

- [ ] **Step 2: Write `ApiRateLimitIT`** (`extends AppModeIntegrationTest`, a `@Primary MutableClock` test configuration, default limits, no `rate-limit-per-minute` override; read the property names from the merged `application.yml`):

```java
@Test void ingestIsLimitedTo10PerMinute()     // 10 requests with no file part (400), the 11th is 429 RATE_LIMITED with Retry-After > 0; after clock.advance(61s) a request is 400 again
@Test void queryIsLimitedTo30PerMinute()      // 30 blank-question requests (400), the 31st is 429
@Test void documentsListAndDeleteShareA60PerMinuteLimit()  // 60 list calls, then the 61st delete is 429
```

- [ ] **Step 3: Run** `./mvnw -q verify -Dit.test='ApiEndToEndIT,ApiRateLimitIT' -DskipTests=false` (or `./mvnw -q failsafe:integration-test failsafe:verify -Dit.test=...` after `package`). Expected: PASS. A failure that points at an endpoint's behaviour rather than the test is a real finding from TKT-3 to TKT-6: fix the test only when the design of that ticket allows what the test does; otherwise stop and report it.
- [ ] **Step 4: Commit** `git add src/test/java/com/ragcapstone/api` then `git commit -m "test(api): cover success and error cases of all four endpoints"`.

### Task 4 [RagCapstone]: Compose stack test (AC1, AC3)

**Files:**
- Create (tests): `src/test/java/com/ragcapstone/stack/ComposeProject.java`, `src/test/java/com/ragcapstone/stack/ComposeStackIT.java`

**Interfaces:**
- Produces: `ComposeProject` (test helper, drives the `docker compose` CLI because Testcontainers' Compose support would not run the repo's own file with fixed loopback ports):
  - `static ComposeProject create(Path envFile)`; project name `ragcapstone-it-<random 8 hex>`; executable from system property `compose.executable` (default `docker`).
  - `static Path generatedEnvFile(int appPort, int dbPort)`: writes a temp file with random hex values (at least 32 characters) for the three database passwords, `RAG_API_KEY`, `RAG_ADMIN_API_KEY` (different), a fake `GEMINI_API_KEY=test-` plus random hex, and `RAG_APP_PORT`, `RAG_DB_PORT`.
  - `static int freePort()`.
  - `Result run(String... composeArgs)`: `docker compose -p <project> --env-file <file> -f docker-compose.yml <args>`; `record Result(int exitCode, String output)`.
  - `String containerId(String service)` (`ps -q`), `String inspect(String containerId, String goTemplate)`, `void destroy()` (`down -v --remove-orphans`, ignores failure, deletes the env file).
  - `static void assertComposeAvailable()`: runs `compose version`; fails with "docker compose v2 (or a Compose provider for Podman) is required for ./mvnw verify".

- [ ] **Step 1: Write the failing tests** in `ComposeStackIT` (`@TestMethodOrder(OrderAnnotation.class)`, `@TestInstance(PER_CLASS)`, `@BeforeAll` calls `assertComposeAvailable`, `@AfterAll` calls `destroy()` on every project it created; timeouts from `compose.build.timeout` default 15 minutes and `compose.healthy.timeout` default 3 minutes; a failed assertion message carries `logs --no-color --tail 80` output, which holds no keys or content):

```java
@Test @Order(1) void appStartsOnlyAfterTheDatabaseIsHealthy()
    // up --build -d with free ports; poll GET http://127.0.0.1:<appPort>/actuator/health until {"status":"UP"};
    // docker compose ps shows app and postgres healthy; the app container's State.StartedAt is not before
    // the End of the first passing entry in postgres' State.Health.Log; `logs app` contains no "Connection refused"
    // and no "PSQLException" (AC1)
@Test @Order(2) void dataSurvivesADownAndUpWithoutVolumeRemoval()
    // exec -T postgres psql -U rag_app -d rag -c "INSERT INTO documents (name, sha256, media_type, chunk_count,
    // quarantined_chunk_count, last_ingested_at) VALUES ('compose-test.txt', repeat('0', 64), 'text/plain', 0, 0, now())";
    // GET /api/documents with X-API-Key RAG_API_KEY lists that name; `down` (no -v); `up -d`; wait healthy;
    // the list still has it (AC3). Adjust the column list to the merged V2 migration if it changed.
@Test @Order(3) void downWithVolumesRemovesTheData()
    // down -v; up -d; wait healthy; the list is empty (the README's reset instruction is true)
@Test @Order(4) void unfilledEnvExampleStopsUpNamingAVariable()
    // a second project whose env file is a copy of .env.example: `config` exits non-zero, output matches
    // "set [A-Z_]+ in \.env", and `ps -a -q` lists no container
```

- [ ] **Step 2: Run** `./mvnw -q verify -Dit.test=ComposeStackIT` (needs a container runtime with Compose; the first image build takes minutes). Expected: FAIL before `ComposeProject` exists, then PASS once written. With Podman instead of Docker a Compose provider is needed (`docker-compose` or `podman-compose` on PATH, and `compose.executable` pointing at `podman` when `docker` isn't available); if none is installed say so in the final report: the test must fail clearly, never skip.
- [ ] **Step 3: Implement `ComposeProject`** with `ProcessBuilder` (argument list, merged stderr, output read to a string, per-call timeout, `destroyForcibly` on timeout). No shell.
- [ ] **Step 4: Run `./mvnw verify`** once end to end. Expected: PASS, with `docker ps -a` showing no `ragcapstone-it-*` containers and `docker volume ls` no `ragcapstone-it-*` volumes afterwards.
- [ ] **Step 5: Commit** `git add src/test/java/com/ragcapstone/stack` then `git commit -m "test(stack): prove wait-for-healthy and persistence with docker compose"`.

### Task 5 [RagCapstone]: Four more corpus documents and dataset items (AC5)

**Files:**
- Create: `src/test/resources/eval/documents-text/{security-policy,expense-policy,support-process,release-notes}.md`
- Create (generated, committed): `src/test/resources/eval/documents/{security-policy.pdf,expense-policy.docx,support-process.pptx,release-notes.html}`
- Modify: `src/test/resources/eval/eval-dataset.json`, `eval/eval-config.yml`, `src/test/java/com/ragcapstone/eval/EvalCorpusBuilder.java` (only if it maps names to formats in a table), `EvalCorpusTest.java`, `EvalDatasetTest.java`
- Create (test): `src/test/java/com/ragcapstone/eval/EvalCorpusIngestTest.java`, `src/test/java/com/ragcapstone/eval/FinalCheckConfigTest.java`

**Interfaces:**
- Consumes (TKT-7): `EvalFiles.documentNames()`, `textCopy(String)`, `dataset()`; `EvalCorpusBuilder.pdf/docx/pptx/html(String)` and `main`; the dataset schema; the text-copy markup (`<!-- page -->`, `<!-- slide -->`); the existing 23 items `q01`–`q23` (`q21`–`q23` unanswerable).
- Produces: items `q24`–`q29`:

| Id | kind | Documents |
|---|---|---|
| q24 | direct | `security-policy.pdf` |
| q25 | direct | `expense-policy.docx` |
| q26 | direct | `support-process.pptx` |
| q27 | direct | `release-notes.html` |
| q28 | multi_chunk | `handbook.pdf`, `expense-policy.docx` |
| q29 | multi_chunk | `security-policy.pdf`, `support-process.pptx` |

- Produces: in `eval/eval-config.yml` (appended; do not touch the existing blocks)

```yaml
final-check:
  expected-documents: 10
  questions: [q01, q04, q05, q07, q10, q11, q14, q15, q17, q19, q20, q21, q22, q23, q24, q25, q26, q27, q28, q29]   # exactly these 20: 17 answerable + the 3 unanswerable
```

  Counts: direct `q01 q05 q07 q11 q15 q17 q24 q25 q26 q27` (10), multi_chunk `q04 q10 q14 q19 q20 q28 q29` (7), unanswerable `q21 q22 q23`; every one of the 10 documents appears in at least one item.

- [ ] **Step 1: Write the failing tests.**

```java
// EvalCorpusTest (TKT-7's, edited)
@Test void tenDocumentsWithTextCopies()          // was six: names listed; each has a non-empty text copy
@Test void corpusHasTheDesignedTypeMix()         // 3 pdf, 2 docx, 2 pptx, 3 html
// EvalDatasetTest (TKT-7's, edited): its minimum-count rules stay as they are (the dataset only grows); add
@Test void newItemsCoverEveryNewDocument()       // q24-q27 direct, one per new document; q28 spans an old and a new document
// FinalCheckConfigTest: reads eval/eval-config.yml with SnakeYAML
@Test void finalListHasTwentyUniqueKnownIds()
@Test void finalListHas17AnswerableAnd3Unanswerable()   // at least 6 direct and at least 5 multi_chunk among the 17
@Test void finalListCoversAllTenDocuments()
@Test void expectedDocumentsMatchesTheCorpusFolder()    // 10 == documentNames().size()
// EvalCorpusIngestTest extends IngestIntegrationTest: uploads each of the 10 files to POST /api/ingest with TEST_API_KEY
@Test void everyCorpusDocumentIngestsCleanly()   // 201 for each, data.quarantinedChunkCount == 0, data.chunkCount > 0, using the fake embedding model
```

  Also keep TKT-7's `corpusHasNoPersonalDataSecretsOrInjection` and `textCopiesAreAsciiOnly` tests running over all 10 (they iterate `documentNames()`).
- [ ] **Step 2: Run** `./mvnw -q test -Dtest='EvalCorpusTest,EvalDatasetTest,FinalCheckConfigTest,EvalCorpusIngestTest'`. Expected: FAIL.
- [ ] **Step 3: Write the four text copies** about the same made-up company the six existing copies use (read them first; reuse the company name, ASCII only, no email address, phone number, long digit run, key-like string or instruction-like phrase). Topics: `security-policy` (3 pages: passwords and devices, handling documents, reporting incidents), `expense-policy` (a DOCX, 8 to 10 headed rules with amounts and approval limits), `support-process` (5 slides: channels, priorities and response times, escalation, closing a ticket, feedback), `release-notes` (HTML: three releases with dated fixes and changes). Each fact a question needs appears in exactly one place and is stated plainly, so the reviewed ground truth is checkable.
- [ ] **Step 4: Generate the four binaries** with `EvalCorpusBuilder` as TKT-7's Task 1 does (extend its name-to-format table when it has one) and commit them.
- [ ] **Step 5: Add `q24`–`q29` to `eval-dataset.json`** by TKT-7's item rules (`reviewed: true`, passages copied verbatim from the text copies, one line each); the multi_chunk items name two documents. Append the `final-check` block to `eval/eval-config.yml`.
- [ ] **Step 6: Run** the step 2 command. Expected: PASS. Then run `./mvnw -q test -Dtest='Eval*'` to confirm TKT-7's other tests still pass; a TKT-7 test that hard-codes six documents or 23 items is edited to the new counts here, nothing else about it changes.
- [ ] **Step 7: Commit** `git add src/test/resources/eval eval/eval-config.yml src/test/java/com/ragcapstone/eval` then `git commit -m "test(eval): grow the corpus to 10 documents and define the final question list"`.

### Task 6 [RagCapstone]: `ragas_eval.py --final` and the app-metrics snapshot (AC5)

**Files:**
- Modify: `eval/ragas_eval.py`

**Interfaces:**
- Consumes (TKT-7, merged names win): `EvalError`, `Item`, `Api`, `QueryResult`, `RunContext`, `load_config`, `load_dataset`, `read_keys`, `check_base_url`, `ingest_corpus`, `run_items`, `build_report`, `error_report`, `run`, `main`, `@self_test`, `DOCUMENTS_DIR`. TKT-9 metric names (map them onto the merged code first, step 1).
- Produces:
  - CLI flag `--final`. Combined with `--skip-ingest` (or `--judge`, when TKT-8's flag exists) it exits 2 with a one-line reason.
  - `select_final_items(items: list[Item], config: dict) -> list[Item]`: returns the items named by `final-check.questions` in that order; raises `EvalError` unless the list has exactly 20 known, unique ids, of which 17 answerable (at least 6 `direct`, at least 5 `multi_chunk`) and all unanswerable ones in the dataset (3), and every file in `DOCUMENTS_DIR` is named by at least one selected item, and the folder holds exactly `final-check.expected-documents` files.
  - `read_admin_key(environ: Mapping[str, str]) -> str`: raises `EvalError("RAG_ADMIN_API_KEY is not set")` (names the variable, never a value).
  - `read_app_metrics(api: Api, admin_key: str) -> dict`: the `appMetrics` object of the design (`readAt`, `query{count, meanMs, maxMs, p95Ms}`, `retrieval{meanMs}`, `embedding{meanMs}`, `generation{meanMs}`, `tokens{input, output}`, `averageSimilarity`, `error: null`); one GET per metric, `X-API-Key` = admin key, tags as repeated `tag=key:value` query parameters, millisecond values rounded to integers.
  - `parse_measurement(body: dict, statistic: str) -> float`: the named entry of `measurements`, or raises `EvalError`.
  - `final_fields(items: list[Item], metrics: dict) -> dict`: `questionSet: "final"`, `corpus {documents, byType}` (file extensions), `appMetrics`.

- [ ] **Step 1: Map TKT-9's meters onto the merged code.** Read the merged observability classes and `application.yml`; confirm the names in this table (and `rag.pipeline` tag values) and write the confirmed values as constants at the top of the new section:

| `appMetrics` field | Meter and request |
|---|---|
| `query.count`, `meanMs`, `maxMs` | `rag.query`: `COUNT`, `TOTAL_TIME / COUNT`, `MAX` (seconds, times 1000) |
| `query.p95Ms` | `rag.query.percentile?tag=phi:0.95` (`VALUE`, seconds) |
| `retrieval.meanMs` | `rag.query.retrieval` |
| `embedding.meanMs` | `gen_ai.client.operation?tag=gen_ai.operation.name:embedding&tag=rag.pipeline:query` |
| `generation.meanMs` | `gen_ai.client.operation?tag=gen_ai.operation.name:chat&tag=rag.pipeline:query` |
| `tokens.input`, `tokens.output` | `gen_ai.client.token.usage?tag=rag.pipeline:query&tag=gen_ai.token.type:input` (and `output`), `COUNT` |
| `averageSimilarity` | `rag.query.retrieval.similarity.average`, `VALUE` |

  If a name or tag differs in the merged code, use the merged one. A metric that does not exist at all means stop and report `Next: /spec TKT-10 --revise`.
- [ ] **Step 2: Write the failing self-tests** (network-free; fake `httpx.Response` objects and a fake clock; added to the existing `@self_test` list):

```python
@self_test
def final_list_valid_passes()                    # the real config + dataset select 20 items in listed order
@self_test
def final_list_problems_exit_two()               # 19 ids, 21 ids, a duplicate, an unknown id, a missing unanswerable, only 5 direct, a document no item names: each raises EvalError
@self_test
def wrong_corpus_count_raises()                  # expected-documents 11 against 10 files
@self_test
def admin_key_missing_names_the_variable_only()  # reason contains RAG_ADMIN_API_KEY and none of a fake key value
@self_test
def metrics_parse_into_app_metrics()             # canned Actuator bodies give meanMs 2310, p95Ms 4100, tokens 51200/4300, averageSimilarity 0.82, error None
@self_test
def metric_404_or_401_is_recorded_as_status_only()   # a 404 on token usage and a 401 on rag.query: appMetrics.error == "HTTP_404" / "HTTP_401", exit code 2, no body text in the report
@self_test
def final_flag_conflicts_exit_two()              # --final with --skip-ingest
@self_test
def final_report_has_no_text_fields()            # keys of the whole report limited to the design's names; no string value longer than 80 characters that is not a known label
```

- [ ] **Step 3: Run** `eval/.venv/bin/python eval/ragas_eval.py --self-test` (Windows: `eval\.venv\Scripts\python.exe`). Expected: the new cases FAIL.
- [ ] **Step 4: Implement.** `run` gains a `--final` branch: validate (`select_final_items`, admin key, flag conflicts) before any call, exit 2 on failure with TKT-7's error-report shape plus `"questionSet": "final"`; otherwise ingest all 10 documents, `run_items` over the selected 20, then `read_app_metrics`, then merge `final_fields` into the report. A metrics failure sets `appMetrics.error` to `HTTP_<status>` or the exception class name and the exit code to 2, whatever the gate says. `--final` reuses TKT-7's gate and targets unchanged. Add `--final` and the admin key to `--help`; the app-metrics URL uses the same loopback-checked base URL and `httpx` client.
- [ ] **Step 5: Run** the self-test again. Expected: every case `PASS`, exit 0. Also run `python eval/ragas_eval.py --final --base-url http://example.org` (exit 2, loopback reason) and `python eval/ragas_eval.py --final` with no `RAG_ADMIN_API_KEY` (exit 2, names the variable).
- [ ] **Step 6: Commit** `git add eval` then `git commit -m "feat(eval): add --final mode with an app-metrics snapshot"`.

### Task 7 [RagCapstone]: CI workflow amendment and baseline note

**Files:**
- Modify: `.github/workflows/rag-eval.yml`, `src/test/java/com/ragcapstone/eval/RagEvalWorkflowTest.java`, `eval/baseline/README.md`

**Interfaces:**
- Consumes (TKT-7): the workflow's nine steps in the order of its design; `RagEvalWorkflowTest` helpers that find a step by name or content.
- Produces: the workflow generates and masks `RAG_ADMIN_API_KEY`, starts only `postgres`, and passes the admin key to the jar.

- [ ] **Step 1: Write the failing test** in `RagEvalWorkflowTest` (the existing tests stay as they are):

```java
@Test void composeStartsOnlyPostgresAndAdminKeyIsGenerated()
    // the step containing "docker compose up -d --wait" also contains " postgres" and no other service name;
    // some step contains "RAG_ADMIN_API_KEY" together with "openssl rand -hex 32" and "::add-mask::";
    // the step that runs "java -jar" references RAG_ADMIN_API_KEY
```

- [ ] **Step 2: Run** `./mvnw -q test -Dtest=RagEvalWorkflowTest`. Expected: the new test FAILS.
- [ ] **Step 3: Edit the workflow** as the design's amended bullet says: step 3 also generates and masks `RAG_ADMIN_API_KEY` (a different value from `RAG_API_KEY`, exported to `$GITHUB_ENV`); step 4 becomes `docker compose up -d --wait postgres` with `GEMINI_API_KEY: ${{ secrets.GEMINI_API_KEY }}` set in that step's `env` only; step 5's `env` adds `RAG_ADMIN_API_KEY`. Do not change permissions, SHAs or the other steps. If the merged workflow already has one of these, add only what is missing.
- [ ] **Step 4: Add one sentence** to `eval/baseline/README.md`: the baseline was recorded on the 6-document corpus before TKT-10 and isn't directly comparable to runs on 10 documents.
- [ ] **Step 5: Run** `./mvnw -q test -Dtest='RagEvalWorkflowTest,Eval*'`. Expected: PASS.
- [ ] **Step 6: Commit** `git add .github/workflows/rag-eval.yml src/test/java/com/ragcapstone/eval eval/baseline/README.md` then `git commit -m "ci(eval): start only postgres in rag-eval and generate the admin key"`.

### Task 8 [RagCapstone]: README reorganized for a new developer (AC6)

**Files:**
- Modify: `README.md`
- Create (test): `src/test/java/com/ragcapstone/stack/ReadmeTest.java`

**Interfaces:**
- Consumes: the merged README sections of TKT-1 to TKT-9 (read them all first), `.env.example` (Task 2), the `--final` procedure (Task 6).
- Produces: `## ` headings, in this order, keeping every existing heading text verbatim (earlier tickets' README tests assert them; find them with `git grep -n "README" src/test` before editing): `What this is`, `Prerequisites`, `Quick start`, `Running the app on the host`, the existing API and ingestion sections, `Tests`, the existing `Evaluating quality (RAGAS)` and TKT-8 judge sections, a new `Final check`, the existing MCP server and `Observability` sections, `Configuration`, `Troubleshooting`.

- [ ] **Step 1: Write the failing test** `ReadmeTest`:

```java
@Test void hasTheSectionsAReaderNeeds()          // the nine headings above that are new or renamed exist as "## <name>"
@Test void earlierSectionHeadingsAreKept()       // every "## " heading in git show HEAD:README.md as of the merge base still exists (read the list from a constant copied at implementation time)
@Test void quickStartHasTheOneCommand()          // the Quick start section contains "cp .env.example .env", "docker compose up --build -d", "/actuator/health", "docker compose down -v"
@Test void finalCheckSectionHasTheProcedure()    // contains "ragas_eval.py --final", "eval/final-check/", "RAG_ADMIN_API_KEY", "0.70", "0.80", "0.75", "0.85"
@Test void configurationTableListsEveryEnvVariable()   // each NAME in .env.example, plus RAG_APP_PORT and RAG_DB_PORT, appears in the Configuration section
@Test void troubleshootingCoversTheKnownFailures()     // contains "RAG_APP_PORT", "down -v", "set ", "Podman"
```

- [ ] **Step 2: Run** `./mvnw -q test -Dtest=ReadmeTest`. Expected: FAIL.
- [ ] **Step 3: Reorganize `README.md`.**
  - Move the existing sections into the order above and change no wording that other tests assert.
  - **Quick start:** `cp .env.example .env` and fill each value (`openssl rand -hex 32` for passwords and keys, with a PowerShell form); `docker compose up --build -d`; `curl http://127.0.0.1:8080/actuator/health`; a first upload, question, list and delete with `curl` and the right header; `docker compose logs app`; `docker compose down` keeps data and `docker compose down -v` deletes everything and re-runs the init script.
  - **Running the app on the host:** the existing export-and-`./mvnw spring-boot:run` flow with the database in Compose via `docker compose up -d postgres` (all six required variables must still be set in `.env` or the shell, because Compose checks the whole file). Update TKT-7's baseline and CI wording the same way where it says `docker compose up -d`: use `docker compose up -d postgres`.
  - **Tests:** what `./mvnw verify` runs (including the full-API suite and the compose test), that it needs a container runtime with Compose, that the first image build takes a few minutes, that no test calls Gemini, and `./mvnw spotless:check`.
  - **Final check:** fresh stack (`docker compose down -v`, `up --build -d`), `eval/.venv`, export `GEMINI_API_KEY`, `RAG_API_KEY`, `RAG_ADMIN_API_KEY`, then `python eval/ragas_eval.py --final --label final --out eval/final-check/final.json` and update `eval/final-check/README.md`; required (3 refusals, 0.70 / 0.80) versus recorded (0.75 / 0.85); a link to the latest result; a line that CI's `rag-eval` now ingests 10 documents.
  - **Configuration:** one table of every variable and who reads it (Compose, app, app on host, MCP, evaluation, CI), plus `RAG_APP_PORT` (default 8080) and `RAG_DB_PORT` (default 5432), plus links to the `rag.*` settings.
  - **Troubleshooting:** port in use (`RAG_APP_PORT`, `RAG_DB_PORT`); "set X in .env"; the init script only runs on an empty volume (`down -v`); app reports DOWN (`docker compose logs postgres`); a Podman note (a Compose provider is needed).
- [ ] **Step 4: Run** `./mvnw -q test -Dtest='ReadmeTest,Eval*'`. Expected: PASS.
- [ ] **Step 5: Follow the Quick start by hand** on this machine if a Compose-capable runtime and a real `GEMINI_API_KEY` exist (health `UP`, one upload and one question); otherwise say in the final report that it was not run. Never mark it as done unrun.
- [ ] **Step 6: Commit** `git add README.md src/test/java/com/ragcapstone/stack/ReadmeTest.java` then `git commit -m "docs(readme): reorganize for a new developer, add quick start and final check"`.

### Task 9 [RagCapstone]: Record the final check and assert it (AC5)

**Files:**
- Create: `eval/final-check/final.json`, `eval/final-check/README.md`
- Create (test): `src/test/java/com/ragcapstone/eval/FinalCheckRecordTest.java`

**Interfaces:**
- Consumes: `eval/ragas_eval.py --final` (Task 6), the Quick start and Final check procedures (Task 8).
- Produces: the committed record the test reads.

- [ ] **Step 1: Write the failing test** `FinalCheckRecordTest` (Jackson; reads files from the repo root):

```java
@Test void recordExistsAndIsTheFinalQuestionSet()     // final.json parses; questionSet "final"; corpus.documents 10; dataset.answerable 17, unanswerable 3
@Test void gatePassedWithAllRefusals()                // gate.passed true; unanswerableRefused 3 of 3
@Test void appMetricsWereRecorded()                   // appMetrics non-null, error null, query.count >= 20
@Test void readmeStatesEachTargetAsMetOrMissed()      // eval/final-check/README.md has a line for context precision and one for faithfulness, each with "met" or "missed"
@Test void aMissedTargetHasAFollowUpSection()         // when a "missed" appears, the README has a "Follow-up needed" heading
@Test void recordHoldsNoTextFields()                  // no key named question, answer, text, chunk or prompt anywhere in final.json
```

- [ ] **Step 2: Run** `./mvnw -q test -Dtest=FinalCheckRecordTest`. Expected: FAIL (files missing). This test stays red until step 3, by design: a missing or failed record blocks the ticket.
- [ ] **Step 3: Record the run. This step needs a person with a real `GEMINI_API_KEY` and a Compose-capable container runtime; if either is missing, stop and report it. Never write numbers by hand, copy another run, or edit `final.json`.** Follow the README's Final check procedure from a fresh stack. Exit code 0 means the gate passed. Exit code 1 means the gate failed (a refusal missed, or a score under 0.70 / 0.80): do not tune anything; commit nothing, and report the result so the ticket is blocked as the design says. Exit code 2 is an error: fix the cause (not the thresholds) and run again.
- [ ] **Step 4: Write `eval/final-check/README.md`** from `final.json` only: a table with each metric against its target and `met` or `missed`, the gate thresholds and result, refusals `3/3`, the app-metrics snapshot, the commit, the date, the judge model and the RAGAS version, then two or three plain sentences on what the result shows. For a missed target add a `## Follow-up needed` section naming the metric and the gap, for a later ticket. No question, answer or document text.
- [ ] **Step 5: Run** `./mvnw -q test -Dtest=FinalCheckRecordTest`, then the full `./mvnw verify`. Expected: PASS.
- [ ] **Step 6: Commit** `git add eval/final-check src/test/java/com/ragcapstone/eval/FinalCheckRecordTest.java` then `git commit -m "test(eval): record the final 10-document, 20-question check"`.
