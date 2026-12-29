# TKT-9: Observability

## Summary for product

**What the customer can do**
- A developer can see how fast the system answers questions and what it uses. They can see the total time per question, the time spent finding passages, turning the question into a searchable form, and writing the answer, as well as how well the found passages matched and how much of the answering service's capacity (counted in text units) was used.
- They can look at each question in the system's log to see what was asked, how long it took and how many passages were found.

**What they'll see**
- A built-in status page of the running system lists these figures. It shows running totals, averages, the slowest time, and typical and near-worst times.
- The figures for asking questions are kept apart from the figures for uploading documents.
- One log entry per question. It shows the question with personal details blanked out, how long it took, how many passages were found and used, how long the finding and writing steps took, and how well the passages matched.
- A warning in the security log when a question uses far more text units than normal.

**Rules and limits**
- The figures page needs a separate admin key. The key used for uploading and asking questions doesn't open it. The basic "is it running" check stays open.
- The system won't start without the admin key. The key must be long enough and different from the uploading key.
- The log never contains document text, passage text, or the written answer. It never contains keys either.
- Personal details in a question (such as email addresses or phone numbers) are blanked out before the question reaches the log.
- A question that is turned away (too long, looks like instructions to the system, or contains a secret key) is logged by fingerprint only, never its words.
- A question uses about 3,400 text units at most in normal use. The warning appears above 4,000, a setting that can be changed.

**Not included**
- Any outside monitoring or dashboard tool, charts, or alerts sent anywhere.
- Figures for uploading documents.
- Keeping logs in a file. The log still only appears on screen.
- A web page for these figures.

**Decisions that affect the product**
- The log now shows each question's words, with personal details blanked out. Before, the log only kept a fingerprint of each question.
- Reading the figures needs its own admin key, separate from the key for uploading and asking.
- The figures for writing answers and for text units come straight from the answering toolkit's own measurements.
- The figures page has no limit on how often it can be opened, because it only accepts the long admin key and is only reachable from the same computer.

## Context

RagCapstone is a training capstone, built to production standards and run locally. It answers from our own documents, shows where each answer came from, and says it doesn't know when the documents don't cover the question. This ticket makes the question path measurable:
- Actuator metrics for total query, embedding, retrieval and generation latency, the average similarity of retrieved chunks, and generation token usage (AC1);
- one log line per query with the question, `latencyMs` and the number of chunks retrieved, never document content (AC2).

An external monitoring stack is out of scope.

The ticket's shared constraints apply. The stack is Java 21, Maven, Spring Boot 3, Spring AI, Spring Data JPA, PostgreSQL with PGVector and Apache Tika. Generation uses `gemini-2.5-flash` at temperature 0.1 and Gemini embeddings, reached only through Spring AI. Settings live in `application.yml`, and API keys come from environment variables and are never logged. Document and chunk content is never logged, and there is one backend repository. The ticket assumes local, single-user use with non-confidential sample documents.

**What this builds on.** RagCapstone's `main` (this ticket's snapshot, `253c548`) holds TKT-1 and TKT-2 only. Three designs this one depends on are approved but none is merged yet:
- **TKT-3** (`docs/specs/TKT-3-embed-store-ingest-design.md`): the `X-API-Key` filter (`IngestAuthFilter`), `RAG_API_KEY` and its failure analyzer, `ResilientEmbeddingModel`, and the fake `EmbeddingModel` used in tests.
- **TKT-4** (`docs/specs/TKT-4-retrieve-relevant-chunks-design.md`): `QueryEmbeddingService`, `RetrievalService`, and retrieved chunks with a cosine `score`.
- **TKT-5** (`docs/specs/TKT-5-answer-with-citations-design.md`), which the ticket depends on, provides:
  - `QueryService` and its flow: screen, retrieve, re-check, build, generate, validate, cite, audit;
  - `QuestionScreeningService`, which returns the PII-redacted question;
  - `GenerationService`, which runs `ChatClient` on a bounded executor under a deadline;
  - `QueryAuditLogger` and its `query answered` INFO line with `questionSha256`, `questionLength`, `latencyMs`, `chunkCount`, `citedCount`, `retrievalEnabled` and `outcome`;
  - the test `ScriptedChatModel`.

TKT-4's and TKT-5's designs currently disagree on the `RetrievalService` call (TKT-5's plan records this as an open dependency). This design depends only on there being one retrieval call in `QueryService` that returns chunks with a `score`. The plan maps every hook point below onto the merged code. `/develop` for TKT-9 can start only once TKT-5 is merged. The base check in `/plan` brings this ticket onto that `main`.

There is no Project Context in RagCapstone (no `CLAUDE.md` or `.claude/`). The org conventions apply, and so does `.claude/conventions/stack/backend/java/springboot.md` as earlier tickets used it. The repo is existing, so it gets no stack step.

## Repos

| Order | Repo | What changes |
|---|---|---|
| 1 | RagCapstone | New `observability` package: the `rag.query` and `rag.query.retrieval` observations, similarity meters, the `rag.pipeline` observation filter, and the input-volume alert handler. `AdminApiKeyFilter` with `RAG_ADMIN_API_KEY` and its failure analyzer. Actuator `metrics` exposed. `QueryService`, `GenerationService`'s executor and `QueryAuditLogger` (TKT-5) extended. New `rag.observability` and `management.*` config, tests, README, `.env.example`. Carries this design and the plan. |

SampleRepoAIDLC_FE is untouched. It is an unrelated Angular habit-tracker frontend, and the ticket asks for one backend repository.

## Decisions made during design

| # | Decision | Chosen | Why |
|---|---|---|---|
| 1 | Repos touched | RagCapstone only | Human accepted the scope check. |
| 2 | Stack | Existing repo, no stack file (`stack: []`) | H-14: RagCapstone already has code. |
| 3 | How metrics are built | Spring AI 1.1.8's built-in observations for embedding and generation latency and token usage (`gen_ai.client.operation`, `gen_ai.client.token.usage`). Own observations and meters for total, retrieval and similarity. | Human's choice (approach B) over the agent's recommended own `rag.query.*` meters for every stage. |
| 4 | Telling query calls from ingestion calls | An `ObservationFilter` tags Spring AI observations `rag.pipeline=query` when they run inside `rag.query`, otherwise `other` | Agent's call. Without it, query and ingestion embeddings are mixed (accepted in section 1). |
| 5 | Retrieval latency | `rag.query.retrieval` times the whole retrieval call, so it includes the query embedding. Embedding is also timed on its own by Spring AI. | Agent's call (accepted). |
| 6 | Average similarity | One sample per retrieved chunk (every chunk retrieval returns, before TKT-5's re-check), plus a gauge of total ÷ count since start | Agent's call (accepted). Actuator shows a summary's count and total but not its mean, so the gauge exposes the average directly. |
| 7 | Percentiles | p50 and p95 for `rag.query`, `rag.query.retrieval` and `gen_ai.client.operation`, set in `application.yml` | Agent's call (accepted). Helps find slowness. |
| 8 | Generation on TKT-5's worker thread | The bounded executor is wrapped with Micrometer context propagation, so the chat observation is a child of `rag.query` | Needed for decision 4 (accepted). |
| 9 | Unusual input volume (PI-39, applies now that token usage is monitored) | An observation handler on chat calls reads input tokens. Above `rag.observability.input-token-alert-threshold` (default 4000), it writes a WARN on `ragcapstone.security` (request ID, token count, threshold) and increments `rag.query.input-volume-alerts`. | Agent's call (accepted). Normal maximum ≈ 3,400 tokens (system prompt + 256 question tokens + 5 × 512 context tokens). |
| 10 | Question in the per-query log (AC2 vs DATA-33, TKT-5 decision 11) | The PII-redacted question text, with CR/LF, ANSI codes and U+2028/U+2029 escaped. Only when screening finished with a redacted, secret-free question. Rejections (400, 422) log the fingerprint and length only. | **Human's choice.** It deliberately changes TKT-5's decision 11 (fingerprint only) and its log test. It reads DATA-33's "redact at field level before anything is written" as allowing redacted question text. The security and retrieval-audit logs stay hash-only. |
| 11 | Extra fields on the per-query log line | `retrievalMs`, `generationMs`, `averageSimilarity` | Agent's call (accepted). Covers "per-query logging" for finding slowness. |
| 12 | Metrics route protection (API-27, SPRING-08) | Actuator exposes `health,metrics`. `AdminApiKeyFilter` guards `/actuator/**` except `/actuator/health`, checking `X-API-Key` against a new `RAG_ADMIN_API_KEY`. | **Human's choice** of a separate admin key over reusing `RAG_API_KEY`. The separate key is the explicit admin role. |
| 13 | Admin key rules | Required at startup, at least 32 characters, different from `RAG_API_KEY`. Otherwise startup fails, naming the variable and never the value. | Agent's call (accepted). Same rules as TKT-3's key. |
| 14 | Rate limit on the admin route (API-35) | None | Agent's call (accepted). A random 32+ character key can't be brute-forced, and the app listens only on `127.0.0.1`. |
| 15 | Prometheus endpoint | Not exposed | An external stack is out of scope. |
| 16 | Spring AI content logging | `log-prompt`, `log-completion` and error logging of content stay off, set explicitly | DATA-33. |
| 17 | Log retention (DATA-03) | Nothing to set | In app mode the app logs to the console only and writes no log file. |

## Architecture

```
HTTP ──> RequestIdFilter ──> AdminApiKeyFilter (/actuator/** except /actuator/health: X-API-Key == RAG_ADMIN_API_KEY)
                                   │
                                   ▼
                         Actuator /actuator/metrics[/<name>?tag=k:v]   (exposure: health, metrics)
                                   ▲  reads
                                   │
                            MeterRegistry  <── DefaultMeterObservationHandler (timers from observations)
                                   ▲        <── Spring AI ChatModel/EmbeddingModel meter handlers (gen_ai.*)
                                   │        <── InputVolumeAlertHandler (PI-39)
                                   │
POST /api/query ──> QueryService.answer  [Observation "rag.query", outcome tag]   (TKT-5)
                      ├─ screen question (TKT-5)
                      ├─ [Observation "rag.query.retrieval"] RetrievalService (TKT-4)
                      │      └─ EmbeddingModel.call  [Spring AI "gen_ai.client.operation", embedding]  ─┐
                      ├─ QuerySimilarityMeters.record(scores)                                          │ RagPipelineObservationFilter:
                      ├─ GenerationService (TKT-5) ── executor with context propagation                │ inside "rag.query" → rag.pipeline=query
                      │      └─ ChatModel.call [Spring AI "gen_ai.client.operation", chat              │ otherwise          → rag.pipeline=other
                      │                         + "gen_ai.client.token.usage"]                         ─┘
                      └─ QueryAuditLogger "query answered" (+ question (redacted), retrievalMs, generationMs, averageSimilarity)
```

Nothing is stored. Meters live in memory and reset on restart.

## Components

### RagCapstone

All under `src/main/java/com/ragcapstone/` unless noted; tests mirror it. Class names are proposals. The plan maps the TKT-4/TKT-5 hook points onto the merged classes. App-mode components are `@Profile("!mcp")` unless stated.

- **`observability/QueryObservations`**: names and low-cardinality keys in one place.
  - `rag.query` (key `outcome`: `ANSWERED`, `INSUFFICIENT`, `REJECTED`, `FAILED`, TKT-5's outcome values);
  - `rag.query.retrieval`;
  - the key `rag.pipeline` with values `query` and `other`.
- **`QueryService` (TKT-5), extended:**
  - `answer` runs inside an `Observation` named `rag.query`, made current for the whole call. On every exit it sets `outcome` from the trace TKT-5 already fills, and on a failure it records the error, so the tag carries the exception class only.
  - The retrieval call runs inside a nested `Observation` named `rag.query.retrieval`.
  - After retrieval, the scores of all returned chunks go to `QuerySimilarityMeters.record(...)`.
  - It measures `retrievalMs` and `generationMs` (`System.nanoTime`, only for steps that ran) and the per-query average similarity into TKT-5's `QueryTrace`.
  - `DefaultMeterObservationHandler` (Spring Boot's auto-configuration) turns both observations into timers of the same names, plus `.active` long-task timers.
- **`observability/QuerySimilarityMeters`** (`@Component`):
  - a `DistributionSummary` named `rag.query.retrieval.similarity` (base unit none, one sample per chunk score);
  - a `Gauge` named `rag.query.retrieval.similarity.average`, reporting `total / count`, or `0` before any sample (a `DoubleAdder` and a `LongAdder`, thread-safe).
  - `record(List<Double>)` does nothing on an empty list, so a query with no chunks adds no sample.
- **`observability/RagPipelineObservationFilter`** (`ObservationFilter` bean, all profiles): for a context that is a Spring AI `ChatModelObservationContext` or `EmbeddingModelObservationContext`, it walks the parent chain. If it finds a `rag.query` observation it adds the low-cardinality key `rag.pipeline=query`, otherwise `rag.pipeline=other`. It never adds high-cardinality values. The plan confirms that filters run before the meter handlers in Micrometer's stop sequence, so the key appears on `gen_ai.client.operation` and `gen_ai.client.token.usage`. If it doesn't, it uses an `ObservationConvention` wrapper on the models instead, with the same result.
- **`GenerationService` (TKT-5), extended:** its bounded executor is wrapped with Micrometer context propagation (`ContextExecutorService` / `ContextSnapshot`), so the observation current on the request thread is current on the worker thread. Nothing else in it changes. The plan confirms that `io.micrometer:context-propagation` is already on the classpath through Spring Boot. If it isn't, it is added under the OSS conventions.
- **Spring AI built-ins (no new code):**
  - `gen_ai.client.operation`: a timer per model call, tagged `gen_ai.operation.name` (`embedding`, `chat`), `gen_ai.system`, `gen_ai.request.model`, `gen_ai.response.model` and the new `rag.pipeline`.
  - `gen_ai.client.token.usage`: a counter tagged `gen_ai.token.type` (`input`, `output`, `total`), plus the same model keys and `rag.pipeline`.

  Both come from Spring AI's chat/embedding observation auto-configuration with the actuator's `MeterRegistry`. `GoogleGenAiTextEmbeddingModel` (checked in the 1.1.8 jar) and `GoogleGenAiChatModel` record observations. When the model retries a call, each attempt is timed separately. `ChatClient`'s own `spring.ai.chat.client` observation also appears, and nothing depends on it.
- **`observability/InputVolumeAlertHandler`** (`ObservationHandler<ChatModelObservationContext>`): on stop, it reads `response.metadata.usage.promptTokens`. When that is above `rag.observability.input-token-alert-threshold`, it:
  - writes a WARN on `ragcapstone.security`, message `input volume above threshold`, with fields `requestId`, `inputTokens`, `threshold` and `pipeline`;
  - increments the counter `rag.query.input-volume-alerts`, tagged `rag.pipeline`.

  Usage missing → nothing, beyond a DEBUG note without content. Any exception inside it is caught and logged at ERROR without content.
- **`QueryAuditLogger` (TKT-5), extended:** the INFO/WARN/ERROR `query answered` line gains:
  - `question`: the screened, PII-redacted question from `QuestionScreeningService`. It is passed through `LogSafe.escape`: CR, LF, other C0 controls, ANSI escape sequences, U+2028 and U+2029 become visible escapes such as `\n` and ` `. It is present only when screening completed, so it is absent for 400 `VALIDATION_ERROR`, 422 `QUERY_REJECTED` and 422 `SECRET_IN_QUESTION`.
  - `retrievalMs` and `generationMs` (absent when the step didn't run);
  - `averageSimilarity` (absent with no chunks).

  `questionSha256` and `questionLength` stay, from the original question. The security audit line is unchanged and hash-only.
- **`QueryTrace` (TKT-5), extended:** fields `redactedQuestion`, `retrievalMs`, `generationMs` and `averageSimilarity`.
- **`web/LogSafe`**: a small static escape helper (WEB-71), unit-tested.
- **`web/AdminApiKeyFilter`** (`OncePerRequestFilter`, app mode, ordered after `RequestIdFilter`): it applies to `/actuator` and every path under `/actuator/`, except `/actuator/health` and `/actuator/health/**`.
  - `X-API-Key` is compared with `MessageDigest.isEqual` against `RAG_ADMIN_API_KEY`'s UTF-8 bytes.
  - A missing or wrong key → 401 `AUTHENTICATION_REQUIRED` with TKT-3's envelope and message, the same for both cases, logged at WARN with request ID and path.
  - `RAG_API_KEY` is never accepted here.
- **`config/AdminProperties`**: `rag.admin`, a `@Validated` record with `apiKey` (`@NotBlank`, `@Size(min = 32)`, bound from `${RAG_ADMIN_API_KEY:}`), active outside `mcp`. A startup check fails when it equals `rag.ingest.api-key` (TKT-3).
- **`config/MissingAdminApiKeyFailureAnalyzer`**: like TKT-3's. Description: "RAG_ADMIN_API_KEY environment variable is not set, is shorter than 32 characters, or equals RAG_API_KEY." Action: "Set RAG_ADMIN_API_KEY to a different random value of at least 32 characters before starting the application." It never prints a value. Registered in `META-INF/spring.factories`.
- **`config/ObservabilityProperties`**: `rag.observability`, a `@Validated` record with `inputTokenAlertThreshold` (positive int).
- **`application.yml`** additions (exact Spring AI property names confirmed by the plan against 1.1.8):
  ```yaml
  spring:
    ai:
      chat:
        observations:
          log-prompt: false
          log-completion: false
          include-error-logging: false
  management:
    endpoints:
      web:
        exposure:
          include: health,metrics
    metrics:
      distribution:
        percentiles:
          rag.query: 0.5,0.95
          rag.query.retrieval: 0.5,0.95
          gen_ai.client.operation: 0.5,0.95
  rag:
    admin:
      api-key: ${RAG_ADMIN_API_KEY:}
    observability:
      input-token-alert-threshold: 4000
  ```
  `management.endpoint.health.show-details: never` and `show-components: never` stay. The `mcp` profile is unchanged: no web server, no actuator web exposure, and no admin key needed.
- **`.env.example`**: `RAG_ADMIN_API_KEY=` placeholder with a comment ("at least 32 characters, different from RAG_API_KEY").
- **`README.md`**: an "Observability" section:
  - every metric name with what it measures and its tags, and the fact that retrieval time includes embedding time;
  - example calls: `curl -H "X-API-Key: $RAG_ADMIN_API_KEY" http://127.0.0.1:8080/actuator/metrics/rag.query` and `…/gen_ai.client.token.usage?tag=rag.pipeline:query&tag=gen_ai.token.type:input`;
  - how to read the averages (`TOTAL_TIME / COUNT`, or the similarity gauge);
  - the alert threshold;
  - what the query log line holds (redacted question, timings, counts) and what it never holds.

  `RAG_ADMIN_API_KEY` goes in the configuration table. TKT-5's "logs hold only the question's SHA-256 and length" sentence is updated.
- **`pom.xml`**: no new dependency expected (Micrometer comes with `spring-boot-starter-actuator`, and Spring AI's observation auto-configuration with the Google GenAI starters). Any addition is checked under the OSS conventions.

## Interfaces

RagCapstone is the only touched repo, so there is no interface between repos. Its external interfaces, and what it uses inside the repo:

**Uses (from TKT-1, TKT-3, TKT-4, TKT-5; unchanged unless listed under Components):**
- `RequestIdFilter`;
- TKT-3's error envelope and `AUTHENTICATION_REQUIRED` message;
- `rag.ingest.api-key`;
- TKT-4's retrieval call (chunks with `score`);
- TKT-5's `QueryService`, `QueryTrace`, `QueryAuditLogger`, `GenerationService` executor and `QuestionScreeningService` result;
- Spring AI's `ChatModelObservationContext` and `EmbeddingModelObservationContext`.

**HTTP: `GET http://127.0.0.1:8080/actuator/metrics` and `/actuator/metrics/{name}[?tag=key:value…]`**
- Header `X-API-Key: <RAG_ADMIN_API_KEY>`. The response is standard Spring Boot Actuator JSON, not the app envelope, e.g.:
  ```json
  { "name": "rag.query", "baseUnit": "seconds",
    "measurements": [ { "statistic": "COUNT", "value": 12 }, { "statistic": "TOTAL_TIME", "value": 31.4 }, { "statistic": "MAX", "value": 4.9 } ],
    "availableTags": [ { "tag": "outcome", "values": ["ANSWERED", "INSUFFICIENT"] }, { "tag": "error", "values": ["none"] } ] }
  ```
- Errors: 401 `AUTHENTICATION_REQUIRED` (app envelope, `X-Request-Id`) for a missing or wrong key, `RAG_API_KEY` included. An unknown metric name gives Actuator's 404.
- `GET /actuator/health` is unchanged: public, `{"status":"UP"}` or 503 `{"status":"DOWN"}`, no details.

**Metrics (AC1)**

| Metric | Type | Tags | Measures |
|---|---|---|---|
| `rag.query` | Timer (+ p50, p95) | `outcome`, `error` | Total time of `QueryService.answer` |
| `rag.query.retrieval` | Timer (+ p50, p95) | `error` | The retrieval call, query embedding included |
| `gen_ai.client.operation` | Timer (+ p50, p95) | `gen_ai.operation.name` = `embedding` / `chat`, `rag.pipeline` = `query` / `other`, model keys | Each embedding call (embedding latency) and chat call (generation latency) |
| `gen_ai.client.token.usage` | Counter | `gen_ai.token.type` = `input` / `output` / `total`, `rag.pipeline`, `gen_ai.operation.name`, model keys | Tokens used (generation: `gen_ai.operation.name=chat`) |
| `rag.query.retrieval.similarity` | DistributionSummary | none | One sample per retrieved chunk's cosine score (count, total, max) |
| `rag.query.retrieval.similarity.average` | Gauge | none | Average retrieved-chunk score since start |
| `rag.query.input-volume-alerts` | Counter | `rag.pipeline` | Chat calls with input tokens over the threshold |

No tag ever carries question, chunk, prompt or answer text, a document name or ID, or a key (DATA-33, DATA-35). Every tag value comes from a fixed set.

**Per-query log line (AC2)** on the application logger, ECS JSON, message `query answered`:

`requestId`, `question` (redacted, escaped; only after screening completed), `questionSha256`, `questionLength`, `latencyMs`, `chunkCount` (chunks retrieved), `citedCount`, `retrievalEnabled`, `retrievalMs`, `generationMs`, `averageSimilarity`, `outcome`, plus `errorCode` on WARN/ERROR lines.

**Security log:** `input volume above threshold` (WARN), with `requestId`, `inputTokens`, `threshold` and `pipeline`.

**Configuration:**
- `rag.admin.api-key` from the new required environment variable `RAG_ADMIN_API_KEY`;
- `rag.observability.input-token-alert-threshold` (4000);
- the `management.*` and `spring.ai.chat.observations.*` keys above.

## Data flow

1. A question reaches `QueryService.answer`, which starts the `rag.query` observation and makes it current.
2. Screening runs (TKT-5). If it rejects the question, the observation ends with outcome `REJECTED` and the log line carries the fingerprint and length only.
3. The retrieval call runs inside `rag.query.retrieval`. Its embedding call is observed by Spring AI as `gen_ai.client.operation{embedding}`, and the filter tags it `rag.pipeline=query`. The scores of the returned chunks go to the similarity summary and gauge, and `retrievalMs` and the per-query average go to the trace.
4. Generation runs on TKT-5's worker thread with the observation context propagated. Spring AI records `gen_ai.client.operation{chat}` and `gen_ai.client.token.usage`, tagged `rag.pipeline=query`, and `InputVolumeAlertHandler` checks input tokens. `generationMs` goes to the trace.
5. `QueryAuditLogger` writes `query answered`, with the redacted question when screening completed. `rag.query` stops with its outcome.
6. An admin reads `/actuator/metrics/...` with `RAG_ADMIN_API_KEY`.

Ingestion embeddings (TKT-3) and the MCP `query_vectors` tool (TKT-4) still produce `gen_ai.client.operation` samples, tagged `rag.pipeline=other`.

**Sensitive data (DATA-02).** The new flow is the redacted question in the application log.

| Where | What it holds |
|---|---|
| Application log (console, ECS) | The PII-redacted, escaped question; its SHA-256 and length; timings, counts, average similarity, outcome |
| Security log | Input-volume alert: request ID, token count, threshold; no text |
| Metrics (memory, Actuator) | Timings, counts, scores, token totals; fixed tag values only |
| Storage | Nothing new |
| Third parties | Nothing new (no telemetry exported) |

A redaction miss in TKT-2's patterns would now reach the log. This is accepted in decision 10. A question carrying a secret is still rejected before anything is sent or logged as text (DATA-26).

## Error handling

- Observability never changes a query's result. A failure in the similarity meters, the filter, the alert handler or the extra log fields is caught at its boundary and logged at ERROR with the exception class and no content. TKT-5's rule that an audit logging failure never changes the response still holds.
- `rag.query` and `rag.query.retrieval` are stopped in `finally` and record the error class (low-cardinality `error` tag, never the message).
- A chat response with no usage metadata records no tokens and triggers no alert (DEBUG note, no content).
- Startup fails, through `MissingAdminApiKeyFailureAnalyzer`, when `RAG_ADMIN_API_KEY` is missing, blank, shorter than 32 characters or equal to `RAG_API_KEY`. The value is never printed.
- A missing or wrong admin key → 401 `AUTHENTICATION_REQUIRED` (same body for both), logged at WARN with request ID and path (4xx at WARN). No stack traces or internal detail in any response.
- Never logged: question text before redaction, chunk, prompt and answer text, `RAG_ADMIN_API_KEY`, `RAG_API_KEY`, `X-API-Key` values, `GEMINI_API_KEY`, the canary (DATA-33).

## Testing

### RagCapstone

JUnit 5. No test calls Gemini or any external service. `./mvnw verify` and `./mvnw spotless:check` must pass. Fixtures use obviously fake data (`example.com`, `test-` keys).

- **Test support.** An observing wrapper around TKT-5's `ScriptedChatModel` and TKT-3's fake `EmbeddingModel`. It records observations with Spring AI's own `ChatModelObservationDocumentation` / `EmbeddingModelObservationDocumentation` and default conventions, and puts scripted `Usage` (input, output, total) in the response. Spring AI's real meter handlers and the app's filter and handlers therefore run in tests.
- **Real model classes.** If the Google GenAI `Client` accepts a base URL, one integration test builds the real `GoogleGenAiChatModel` and `GoogleGenAiTextEmbeddingModel` against a local HTTP stub that returns canned Gemini responses with usage. It proves the real classes emit `gen_ai.client.operation` and `gen_ai.client.token.usage`. If no base URL can be set, the plan records that this is covered by the wrapper only.
- **AC1, end to end** (Testcontainers pgvector, TKT-3 ingest, TKT-4 retrieval, fake models), after one answered question with scripted chunk scores and usage:
  - `/actuator/metrics/rag.query` with the admin key → `COUNT` 1, tag `outcome=ANSWERED`;
  - `rag.query.retrieval` → `COUNT` 1;
  - `gen_ai.client.operation?tag=gen_ai.operation.name:embedding&tag=rag.pipeline:query` and `…chat…` → `COUNT` ≥ 1;
  - `gen_ai.client.token.usage?tag=gen_ai.token.type:input` / `output` / `total` with `rag.pipeline:query` → the scripted values;
  - `rag.query.retrieval.similarity` → count = number of chunks and total = sum of the scores;
  - `rag.query.retrieval.similarity.average` → their mean;
  - p50/p95 percentile meters present for `rag.query`.
- **Outcomes.** Insufficient, rejected (422) and failed (502, 504) questions each add one `rag.query` sample with the right `outcome`. A rejected question adds no retrieval, similarity or `gen_ai` samples.
- **Pipeline tag.**
  - An ingest's embedding calls are tagged `rag.pipeline=other`, a question's `query`.
  - Generation run on the deadline executor (with a scripted delay below the deadline) is still tagged `query`, which proves context propagation.
  - The MCP-profile context starts with the filter present.
- **Similarity meters (unit).** An empty list adds nothing. The gauge is 0 before any sample and the exact mean after. Concurrent records are counted correctly.
- **PI-39.**
  - Scripted input tokens 4001 → one WARN `input volume above threshold` on `ragcapstone.security` with `inputTokens` and `threshold`, and `rag.query.input-volume-alerts` = 1.
  - Input tokens 4000 → nothing.
  - No usage → nothing.
  - The WARN holds no question, prompt or answer text.
  - A handler that throws doesn't change the 200 response.
- **AC2.**
  - A question containing a fake `someone@example.com` → the `query answered` line has `question` with `[REDACTED:EMAIL]` and no raw email, plus `latencyMs`, `chunkCount`, `retrievalMs`, `generationMs` and `averageSimilarity`.
  - A question with an embedded CR/LF and an ANSI sequence → escaped in `question`, and the log event is a single line.
  - Over-long (400), injection (422) and secret (422) questions → no `question` field; `questionSha256` and `questionLength` present.
  - Retrieval off → no `retrievalMs` or `averageSimilarity`.
- **Log content (TKT-5's `QueryLogContentTest`, adjusted).** Over answered, insufficient, rejected and failed queries:
  - the redacted question appears only in the `question` field of `query answered`;
  - no event contains raw PII from the question, chunk text, answer text, prompt text, the canary, `RAG_API_KEY`, `RAG_ADMIN_API_KEY` or `GEMINI_API_KEY`;
  - the security log contains no question text.
- **Admin auth.**
  - `/actuator/metrics` with no key, with the `RAG_API_KEY` value, or with a wrong key → 401 `AUTHENTICATION_REQUIRED`, same body;
  - with the admin key → 200;
  - `/actuator/health` without a key → 200 `{"status":"UP"}`, no details;
  - `/actuator` (the links page) without a key → 401;
  - `/actuator/prometheus` and `/actuator/env` → not exposed (404), even with the admin key.
- **Startup.** A missing, blank, 31-character, or `RAG_API_KEY`-equal `RAG_ADMIN_API_KEY` → the context fails and the message names `RAG_ADMIN_API_KEY` without its value. The MCP profile starts without it.
- **Config.** `ApplicationYmlTest` asserts:
  - the exposure is `health,metrics`;
  - the percentiles;
  - `input-token-alert-threshold` 4000;
  - the three Spring AI content-logging flags are `false`.

## Out of scope

- An external monitoring stack: Prometheus endpoint, Grafana, OpenTelemetry export, tracing backends, alert delivery (ticket).
- Ingestion metrics (upload, chunking, ingestion embedding latency as its own metric). Ingestion embeddings appear only as `rag.pipeline=other`.
- A log file or log retention in app mode, and changes to the security or retrieval-audit logs.
- Cost in money (only tokens are counted).
- Rate limiting the admin route.
- Any change to SampleRepoAIDLC_FE.
