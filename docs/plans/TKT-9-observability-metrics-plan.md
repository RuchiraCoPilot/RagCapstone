# TKT-9 Observability Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make RagCapstone's question path measurable: Actuator metrics for total, embedding, retrieval and generation latency, average similarity of retrieved chunks and generation token usage (behind a separate admin key), and one log line per query with the redacted question, `latencyMs` and the number of chunks retrieved.

**Architecture:** Spring AI 1.1.8's built-in observations give embedding and chat latency (`gen_ai.client.operation`) and token usage (`gen_ai.client.token.usage`). A new `observability` package adds the `rag.query` and `rag.query.retrieval` observations, similarity meters, an `ObservationFilter` that tags every model call `rag.pipeline=query|other`, and a PI-39 input-volume alert handler. TKT-5's `QueryService`, `GenerationService` executor and `QueryAuditLogger` are extended. A new `AdminApiKeyFilter` guards `/actuator/**` except health with `RAG_ADMIN_API_KEY`. No table, migration or stored state is added.

**Tech Stack:** Java 21, Maven wrapper, Spring Boot 3.5.16 (Actuator, Micrometer 1.15), Spring AI 1.1.8, JUnit 5, AssertJ, Mockito, MockMvc, Testcontainers (TKT-1's pgvector image), Spotless (google-java-format).

**Spec:** `docs/specs/TKT-9-observability-metrics-design.md` (approved at commit `eaf79ae1136439aadbab47ae683072e0320ffb28`). Ticket: `tickets/TKT-9.md`.

## Repo map

| Order | Repo | Tasks | What changes |
|---|---|---|---|
| 1 | RagCapstone | 1–9 | Observability settings and dependency; similarity meters; `rag.pipeline` filter and observing test models; PI-39 alert handler; `rag.query` and `rag.query.retrieval` observations and context propagation; the extended `query answered` log line; admin-key protection and Actuator exposure; end-to-end tests; README and verification |

## Global Constraints

Every task's requirements include these. Values are copied from the ticket, the design and the ADR.

- Java 21, Maven through the committed wrapper (`./mvnw`; `mvnw.cmd` on Windows), Spring Boot 3.5.x, Spring AI 1.1.8. The ticket's Java 21 / Spring Boot 3 overrides the Spring Boot stack guide's SPRING-01; every other `SPRING-*` rule applies (constructor injection only, `@ConfigurationProperties` records marked `@Validated`, no secret in `application.yml`).
- Base package `com.ragcapstone`, package by feature. Every app-mode bean this ticket adds is `@Profile("!mcp")`, except `RagPipelineObservationFilter` and `ObservabilityConfig`, which exist in every profile. The `mcp` profile is unchanged: no web server, no Actuator web exposure, no admin key needed.
- No metric tag, log field or message carries question, chunk, prompt or answer text, a document name or ID, or a key (DATA-33, DATA-35). Every tag value comes from a fixed set. Spring AI content logging (`log-prompt`, `log-completion`, `include-error-logging`) stays `false`, set explicitly.
- Actuator exposes exactly `health,metrics`. `/actuator/prometheus` and `/actuator/env` are not exposed. `management.endpoint.health.show-details` and `show-components` stay `never`.
- `RAG_ADMIN_API_KEY`: required at startup, at least 32 characters, different from `RAG_API_KEY`; compared with `MessageDigest.isEqual`; never logged or put in an error message. `RAG_API_KEY` is never accepted on `/actuator`.
- Alert threshold `rag.observability.input-token-alert-threshold` = `4000` (positive int, in `application.yml`, never in code).
- Observability never changes a query's result: every new step is caught at its boundary and logged at ERROR with the exception class only.
- The security log and the retrieval-audit log stay hash-only. Only the `query answered` line gains the question, and only the PII-redacted, `LogSafe`-escaped text, only when screening finished.
- No test calls Gemini or any external service. `./mvnw verify` and `./mvnw spotless:check` must pass before the PR (SPRING-12, SPRING-13). Fixtures use obviously fake data (`example.com` emails, `test-` keys).
- Generated files: none. `.gitignore` is unchanged.
- Out of scope (do not add): an external monitoring stack (Prometheus endpoint, Grafana, OpenTelemetry export, tracing backends, alerts), ingestion metrics, a log file or retention, cost in money, a rate limit on the admin route, any change to SampleRepoAIDLC_FE.

### Consumed contracts (code not on `main` yet)

`main` (snapshot `253c548`) holds TKT-1 and TKT-2 only. The classes below come from TKT-3, TKT-4 and TKT-5, whose designs and plans are approved but not merged; `/develop` for TKT-9 starts only when TKT-5 is on `main`. Names are from those plans. **Task 1 Step 1 reads the merged classes and adapts the call sites in this plan to the real names** (same behaviour, no other change).

| Consumed | Package | Used as |
|---|---|---|
| `QueryService`, `QueryAnswer` | `query` (TKT-5 Task 10) | `QueryAnswer answer(String question)`; one retrieval call; a `try/finally` that logs the `QueryTrace` |
| `QueryTrace`, `QueryOutcome`, `QueryAuditLogger` | `query` (TKT-5 Task 9) | mutable trace with getters/setters; `enum QueryOutcome { ANSWERED, INSUFFICIENT, REJECTED, FAILED }`; `void log(QueryTrace)` |
| `QuestionScreeningService`, `ScreenedQuestion(text, originalSha256, originalLength)` | `query` (TKT-5 Task 4) | `text` is the PII-redacted question |
| `GenerationService` | `query` (TKT-5 Task 6) | `String generate(Prompt)` on a bounded `ThreadPoolTaskExecutor` under a deadline |
| `ScriptedChatModel`, `QueryTestConfig` | `test:query/support` (TKT-5 Task 6) | `reply`, `failTimes`, `delay`, `received()`, `callCount()` |
| `IngestProperties` (`rag.ingest.api-key`), `IngestConfig` key validator, `MissingApiKeyFailureAnalyzer` | `config` (TKT-3 Task 1) | the pattern `AdminKeyConfig` copies |
| `ApiKeyAuthFilter` (TKT-5 renames TKT-3's `IngestAuthFilter`), its `FilterRegistrationBean` order `HIGHEST_PRECEDENCE + 10` | `web`, `config` | the 401 `AUTHENTICATION_REQUIRED` envelope and message `AdminApiKeyFilter` reuses |
| `ResilientEmbeddingModel`, `EmbeddingModelDecorator`, `FakeEmbeddingModel`, `FakeEmbeddingConfig`, `IngestIntegrationTest` | `ingest`, `test:support` (TKT-3 Tasks 4, 5) | every `EmbeddingModel` bean is wrapped in a retrying decorator; the fake has `calls()`, `failOnCall(n, supplier)` |
| The retrieval call in `QueryService` and `RetrievedChunk.score()` | `retrieval` (TKT-4) | TKT-4's and TKT-5's designs disagree on the call's shape (TKT-5's plan records this); this plan needs only one call that returns chunks with a `score` |

## Review Focus

Inputs the design implies that no test in it names. Each has a test in the task that owns the code.

1. Paths that must not reach Actuator without the key: `/actuator/health/../metrics`, `/actuator//metrics`, `/actuator/metrics/`, `/actuator/metrics;x=1`, `/actuator/health;x=1`, `/ACTUATOR/metrics`, `/actuator/%6Detrics`. All answer 401. Test: Task 7, `AdminApiKeyFilterTest.pathVariantsDoNotBypass`.
2. Odd `X-API-Key` headers on the admin route: empty, 5000 characters, non-ASCII, the right key plus a trailing space. All give the same 401 body and no exception. Test: Task 7, `AdminApiKeyFilterTest.oddKeyHeadersGetTheSame401`.
3. Non-finite scores from the database or model (`NaN`, infinity) must not poison the average gauge for the rest of the run. Test: Task 2, `QuerySimilarityMetersTest.nonFiniteScoresAreIgnored`.
4. A question that looks like a JSON log entry, or holds U+2028, must not forge a second log entry. Test: Task 8, `ObservabilityLogEndToEndTest.jsonLookalikeQuestionCannotForgeALogEntry`.
5. A `rag.query` scope left open after a failure or on a pooled thread would tag later ingestion calls `query`. Tests: Task 5, `QueryObservationTest.observationScopeNeverLeaks`; Task 8, `ObservabilityEndToEndTest.afterAFailedQueryTheNextIngestIsStillTaggedOther`.

**Package check (Task 1).** One package is declared directly: `io.micrometer:context-propagation` (used by the executor wrapping, OSS-11). It exists on Maven Central (versions 1.0.0 to 1.2.1, last updated 2026-02), is a Micrometer project artifact, and its POM says Apache-2.0 (allowed, OSS-16). Spring Boot 3.5.16's BOM manages version 1.1.4, so no version is written in `pom.xml`. It is already in the local Maven repository as a transitive dependency. No other package is added.

---

## Repo 1: RagCapstone

All paths are relative to the RagCapstone repo root. Main code is under `src/main/java/com/ragcapstone/`, tests under `src/test/java/com/ragcapstone/` (written as `main:` and `test:` below).

### Task 1 [RagCapstone]: Contract check, observability settings and dependency

**Files:**
- Create: `main:config/ObservabilityProperties.java`, `main:observability/ObservabilityConfig.java`, `test:config/ObservabilityPropertiesTest.java`
- Modify: `src/main/resources/application.yml`, `pom.xml`, `THIRD_PARTY_NOTICES.md`, `test:config/ApplicationYmlTest.java`

**Interfaces:**
- Produces: `@ConfigurationProperties("rag.observability") @Validated record ObservabilityProperties(@Positive int inputTokenAlertThreshold)`; `@Configuration(proxyBeanMethods = false) @EnableConfigurationProperties(ObservabilityProperties.class) class ObservabilityConfig` (all profiles).

- [ ] **Step 1: Confirm the consumed contracts.** `git fetch`, then read the merged classes in the table above and write the real class, method and constructor names into a scratch note (not committed). Confirm: `QueryService.answer` has exactly one retrieval call and a `try/finally` that logs the trace; `QueryTrace` has plain setters; `GenerationService` owns a bounded executor; `QuestionScreeningService` returns the redacted text. If any of these is missing, stop and report that the design needs `/spec TKT-9 --revise`. Any other difference is adapted in the later tasks' call sites only. Run `./mvnw -q dependency:tree -Dincludes=io.micrometer:context-propagation` and note the version.
- [ ] **Step 2: Write the failing tests.**
  - `ObservabilityPropertiesTest` (`ApplicationContextRunner` with `@EnableConfigurationProperties(ObservabilityProperties.class)`): `bindsTheThreshold` (4000 → `inputTokenAlertThreshold() == 4000`); `zeroAndNegativeFailStartup` (the failure message names `rag.observability.input-token-alert-threshold`).
  - `ApplicationYmlTest`: `observabilitySettingsComeFromYaml` asserts `rag.observability.input-token-alert-threshold` is `4000` and `spring.ai.chat.observations.log-prompt`, `log-completion` and `include-error-logging` are all `false` (boolean, not string). `percentilesBindToTheMeterNames` puts the first YAML document into a `MockEnvironment`, binds `management.metrics` to `org.springframework.boot.actuate.autoconfigure.metrics.MetricsProperties` with `Binder`, and asserts `distribution().getPercentiles()` has the keys `rag.query`, `rag.query.retrieval` and `gen_ai.client.operation`, each `{0.5, 0.95}`.
- [ ] **Step 3: Run `./mvnw -q -Dtest='ObservabilityPropertiesTest,ApplicationYmlTest' test`.** Expected: FAIL.
- [ ] **Step 4: Implement.**
  - `application.yml`, first (all-profiles) document, exactly as the design's additions but **without** the `management.endpoints.web.exposure.include` change (Task 7 makes it, together with the filter that protects it): the three `spring.ai.chat.observations` flags set to `false`, `management.metrics.distribution.percentiles` for the three names, and `rag.observability.input-token-alert-threshold: 4000`. If `gen_ai.client.operation` does not bind (the underscore), write that key as `"[gen_ai.client.operation]"`.
  - `pom.xml`: add `io.micrometer:context-propagation` (no version) next to the other direct dependencies. `THIRD_PARTY_NOTICES.md`: a row for it (version 1.1.4 from the Spring Boot BOM, Apache-2.0, https://central.sonatype.com/artifact/io.micrometer/context-propagation) in the existing direct-dependency table.
  - `ObservabilityProperties` and `ObservabilityConfig` as above.
- [ ] **Step 5: Run the same command.** Expected: PASS. Then `./mvnw spotless:apply`.
- [ ] **Step 6: Commit.** `git add pom.xml THIRD_PARTY_NOTICES.md src/main/resources/application.yml src/main/java/com/ragcapstone/config src/main/java/com/ragcapstone/observability src/test/java/com/ragcapstone/config` then `git commit -m "feat(observability): add observability settings and context-propagation dependency"`.

### Task 2 [RagCapstone]: Query similarity meters

**Files:**
- Create: `main:observability/QueryObservations.java`, `main:observability/QuerySimilarityMeters.java`, `test:observability/QuerySimilarityMetersTest.java`

**Interfaces:**
- Produces:
  - `final class QueryObservations` with `static final String` constants `QUERY = "rag.query"`, `RETRIEVAL = "rag.query.retrieval"`, `OUTCOME_KEY = "outcome"`, `PIPELINE_KEY = "rag.pipeline"`, `PIPELINE_QUERY = "query"`, `PIPELINE_OTHER = "other"`. It imports nothing from `query` (the dependency points the other way).
  - `@Component @Profile("!mcp") class QuerySimilarityMeters(MeterRegistry registry)` with `OptionalDouble record(List<Double> scores)`: adds one sample per finite score to the `DistributionSummary` `rag.query.retrieval.similarity` and to a `DoubleAdder` and `LongAdder`, and returns the mean of the finite scores of this call (empty when there are none). A `Gauge` `rag.query.retrieval.similarity.average` reports `total / count`, or `0` before any sample. Neither meter has tags.

- [ ] **Step 1: Write the failing tests** (`SimpleMeterRegistry`):
  - `emptyListAddsNothing`: `record(List.of())` → summary count 0, result empty, gauge `0.0`.
  - `gaugeIsZeroBeforeAnySample`.
  - `oneSamplePerScoreAndExactMean`: `[0.9, 0.8, 0.7]` → count 3, `totalAmount` within `1e-9` of 2.4, gauge 0.8, return value 0.8; then `[0.6]` → count 4, gauge 0.75, return value 0.6.
  - `nonFiniteScoresAreIgnored` (Review Focus 3): `[NaN, +Infinity, 0.5]` → count 1, total 0.5, return 0.5; a list holding only `NaN` → empty result and the gauge unchanged and finite.
  - `concurrentRecordsAreCounted`: 8 threads each record `[0.5]` 1000 times → count 8000, total within `1e-6` of 4000, gauge 0.5.
  - `metersHaveTheDesignedNamesAndNoTags`.
- [ ] **Step 2: Run `./mvnw -q -Dtest=QuerySimilarityMetersTest test`.** Expected: FAIL.
- [ ] **Step 3: Implement** `QueryObservations` and `QuerySimilarityMeters`; the gauge reads the two adders (`total.sum() / count.sum()` with a zero guard). No `synchronized`.
- [ ] **Step 4: Run the test.** Expected: PASS. `./mvnw spotless:apply`.
- [ ] **Step 5: Commit.** `git commit -m "feat(observability): add the retrieved-chunk similarity meters"` (add both classes and the test).

### Task 3 [RagCapstone]: Pipeline tag filter, observing test models, real-meter wiring

**Files:**
- Create: `main:observability/RagPipelineObservationFilter.java`, `test:support/ObservingChatModel.java`, `test:support/ObservingEmbeddingModel.java`, `test:support/ObservingModelsConfig.java`, `test:observability/RagPipelineObservationFilterTest.java`, `test:observability/ObservabilityWiringTest.java`, `test:observability/RealGeminiModelsObservationTest.java`

**Interfaces:**
- Consumes: Task 2's `QueryObservations`; Spring AI `ChatModelObservationContext`, `EmbeddingModelObservationContext` (builders in 1.1.8: confirm the exact builder methods in the jar).
- Produces:
  - `@Component class RagPipelineObservationFilter implements ObservationFilter` (all profiles) with `Observation.Context map(Observation.Context context)`. For a `ChatModelObservationContext` or `EmbeddingModelObservationContext` it walks `getParentObservation()` through `getContextView().getParentObservation()`; if any ancestor's name is `rag.query` it adds the low-cardinality key `rag.pipeline=query`, otherwise `rag.pipeline=other`. Other contexts are returned untouched. Any exception is caught, logged at ERROR with the class name, and the context returned unchanged.
  - Test support: `ObservingChatModel(ChatModel delegate, ObservationRegistry registry)` implements `ChatModel`, with `ChatModel delegate()` and `ObservingChatModel withUsage(int input, int output, int total)`; `call(Prompt)` runs the delegate inside `ChatModelObservationDocumentation.CHAT_MODEL_OPERATION` with `DefaultChatModelObservationConvention`, replaces the response's usage with the scripted `DefaultUsage` when set, and sets the response on the context before the observation stops. `ObservingEmbeddingModel(EmbeddingModel delegate, ObservationRegistry registry)` does the same with `EMBEDDING_MODEL_OPERATION`. `@TestConfiguration ObservingModelsConfig` holds a static `BeanPostProcessor` (ordered `Ordered.HIGHEST_PRECEDENCE`, so it wraps *inside* TKT-3's retrying decorator and each retry attempt is observed) that wraps every `ScriptedChatModel` and every `FakeEmbeddingModel` bean, and exposes the wrapped fakes to tests the way TKT-3's `IngestIntegrationTest` exposes its fake after decoration.

- [ ] **Step 1: Write the failing tests.**
  - `RagPipelineObservationFilterTest` (no Spring: `ObservationRegistry.create()` with `DefaultMeterObservationHandler(new SimpleMeterRegistry())` and the filter added through `observationConfig().observationFilter(...)`):
    - `chatInsideRagQueryIsTaggedQuery`, `embeddingInsideNestedRetrievalIsTaggedQuery` (`rag.query` → `rag.query.retrieval` → embedding), `noParentIsTaggedOther`, `otherParentIsTaggedOther` (parent named `http.server.requests`).
    - `plainContextsAreUntouched`: an `Observation.Context` that is not a model context gets no `rag.pipeline` key.
    - `aThrowingContextIsReturnedUnchanged`: a `ChatModelObservationContext` subclass whose `getParentObservation()` throws → `map` returns it, no exception.
  - `ObservabilityWiringTest` (`ApplicationContextRunner` with `AutoConfigurations.of(ObservationAutoConfiguration, MetricsAutoConfiguration, SimpleMetricsExportAutoConfiguration, CompositeMeterRegistryAutoConfiguration, ChatObservationAutoConfiguration, EmbeddingObservationAutoConfiguration)`, `ObservabilityConfig`, the filter, and `ConfigDataApplicationContextInitializer` so the real `application.yml` applies; two stub models wrapped by the observing classes, scripted usage 1200/40/1240):
    - `chatInsideRagQueryEmitsTaggedOperationAndTokenMeters`: with a `rag.query` observation current, one chat call → timer `gen_ai.client.operation` tagged `gen_ai.operation.name=chat`, `rag.pipeline=query` with count 1; counter `gen_ai.client.token.usage` tagged `rag.pipeline=query`, `gen_ai.operation.name=chat` with `gen_ai.token.type=input|output|total` equal to 1200, 40 and 1240. **This proves the filter runs before the meter handlers.** If the tag is missing from the meters, use the design's fallback: a `ChatModelObservationConvention` and `EmbeddingModelObservationConvention` extending the defaults and adding the key from the parent chain, registered on the models, with the same assertions.
    - `embeddingOutsideRagQueryIsTaggedOther`.
    - `percentilesExistForTheOperationTimer`: after a call, a meter `gen_ai.client.operation.percentile` exists with `phi` 0.5 and 0.95.
    - `noMeterTagCarriesPromptOrAnswerText`: prompt `PROMPT-MARKER` and answer `ANSWER-MARKER`; no tag value on any meter contains either.
    - `filterIsPresentInTheMcpProfile`: with `spring.profiles.active=mcp` the context has the filter bean.
  - `RealGeminiModelsObservationTest` (Design: Testing, "Real model classes"): a JDK `com.sun.net.httpserver.HttpServer` on `127.0.0.1` port 0 serves canned Gemini JSON for chat (with `usageMetadata` 11/7/18) and for embedding (a 768-value vector). Build `com.google.genai.Client` with `HttpOptions.builder().baseUrl(<stub>)` and a fake key, then the real `GoogleGenAiChatModel` and `GoogleGenAiTextEmbeddingModel` with the observation registry from the wiring above. Inside a `rag.query` observation each call emits `gen_ai.client.operation` tagged `query`, and the chat call emits the three token counters (11, 7, 18). Read the 1.37.0 client to find the request paths and response shapes the stub must serve. If the real classes cannot be pointed at the stub, delete this test and say in the PR description that real-model emission is covered by the wrapper tests only.
- [ ] **Step 2: Run `./mvnw -q -Dtest='RagPipelineObservationFilterTest,ObservabilityWiringTest,RealGeminiModelsObservationTest' test`.** Expected: FAIL.
- [ ] **Step 3: Implement** the filter and the three test-support classes per Interfaces. `ObservingModelsConfig` is only imported by tests that need metrics.
- [ ] **Step 4: Run the same command.** Expected: PASS. `./mvnw spotless:apply`.
- [ ] **Step 5: Commit.** `git commit -m "feat(observability): tag model calls with rag.pipeline and add observing test models"`.

### Task 4 [RagCapstone]: Input-volume alert (PI-39)

**Files:**
- Create: `main:observability/InputVolumeAlertHandler.java`, `test:observability/InputVolumeAlertHandlerTest.java`

**Interfaces:**
- Consumes: `ObservabilityProperties` (Task 1), `QueryObservations` (Task 2), the filter (Task 3), Micrometer `MeterRegistry`, MDC `requestId` (`RequestIdFilter.MDC_KEY`).
- Produces: `@Component @Profile("!mcp") class InputVolumeAlertHandler(ObservabilityProperties props, MeterRegistry registry) implements ObservationHandler<ChatModelObservationContext>`; `onStop(ChatModelObservationContext context)` reads `context.getResponse().getMetadata().getUsage().getPromptTokens()`. Above `props.inputTokenAlertThreshold()` it writes one WARN `input volume above threshold` on logger `ragcapstone.security` with key-values `requestId`, `inputTokens`, `threshold`, `pipeline` (from the context's `rag.pipeline` key, `other` when absent) and increments counter `rag.query.input-volume-alerts` tagged `rag.pipeline`. Usage or prompt tokens missing: a DEBUG note with no content and nothing else. Any exception is caught and logged at ERROR with the class name only.

- [ ] **Step 1: Write the failing tests** (`ObservationRegistry` with the filter and the handler, Logback `ListAppender` on `ragcapstone.security`, `SimpleMeterRegistry`, a scripted `ChatResponse` through `ObservingChatModel`, threshold 4000):
  - `inputAboveThresholdWarnsAndCounts`: input tokens 4001 inside `rag.query` → exactly one WARN with `inputTokens=4001`, `threshold=4000`, `pipeline=query` and the request ID; counter `rag.query.input-volume-alerts{rag.pipeline=query}` equals 1.
  - `exactlyTheThresholdDoesNothing`: 4000 → no event, counter absent.
  - `noUsageOrNullPromptTokensDoesNothing`: a response without usage, and a usage with `null` prompt tokens → no WARN, no counter, no exception.
  - `warnHoldsNoText`: prompt `PROMPT-MARKER`, answer `ANSWER-MARKER` → neither appears in the message or any key-value.
  - `outsideRagQueryIsTaggedOther`.
  - `aFailingMeterRegistryIsContained`: a `MeterRegistry` mock whose `counter(...)` throws → `onStop` returns normally and one ERROR event names the exception class, not its message.
  - `handlerAndMetersAreNotCreatedInTheMcpProfile`: with `spring.profiles.active=mcp`, no `InputVolumeAlertHandler` and no `QuerySimilarityMeters` bean.
- [ ] **Step 2: Run `./mvnw -q -Dtest=InputVolumeAlertHandlerTest test`.** Expected: FAIL.
- [ ] **Step 3: Implement** per Interfaces. `supportsContext` returns true only for `ChatModelObservationContext`.
- [ ] **Step 4: Run the test.** Expected: PASS. `./mvnw spotless:apply`.
- [ ] **Step 5: Commit.** `git commit -m "feat(observability): warn when a chat call's input volume is unusually high"`.

### Task 5 [RagCapstone]: `rag.query` observations, trace fields and context propagation

**Files:**
- Modify: `main:query/QueryService.java`, `main:query/QueryTrace.java`, `main:query/GenerationService.java`, TKT-5's `test:query/QueryServiceTest.java` (constructor arguments only), `main:observability/ObservabilityConfig.java` (contingency below)
- Create: `test:observability/QueryObservationTest.java`, `test:observability/ContextPropagationTest.java`

**Interfaces:**
- Consumes: Tasks 2–4; Spring Boot's `ObservationRegistry` bean; TKT-5's classes per Task 1's note.
- Produces:
  - `QueryService` gains two constructor arguments, `ObservationRegistry observations` and `QuerySimilarityMeters similarity`.
  - `QueryTrace` gains `String redactedQuestion`, `Long retrievalMs`, `Long generationMs`, `Double averageSimilarity`, each with a getter and setter (`null` means the step did not run). Task 6 logs them.
  - `GenerationService`'s executor propagates Micrometer context: when it is a `ThreadPoolTaskExecutor`, `setTaskDecorator(new ContextPropagatingTaskDecorator())`; when it is a plain `ExecutorService`, wrap it with `ContextExecutorService.wrap(executor, ContextSnapshotFactory.builder().build()::captureAll)`.

- [ ] **Step 1: Write the failing tests.**
  - `QueryObservationTest` (TKT-5's `QueryServiceTest` style: Mockito collaborators, real small services, an `ObservationRegistry` with `DefaultMeterObservationHandler` over a `SimpleMeterRegistry`):
    - `answeredQuestionAddsOneRagQuerySample`: timer `rag.query` count 1, tags `outcome=ANSWERED`, `error=none`.
    - `everyOutcomeIsTagged`: no chunks → `INSUFFICIENT`; screening throws `QueryRejectedError` → `REJECTED` with `error=QueryRejectedError`; generation throws `ExternalServiceError` → `FAILED`; the typed error is rethrown unchanged each time; each case adds exactly one `rag.query` sample.
    - `rejectedQuestionAddsNoRetrievalSimilarityOrModelSample`.
    - `retrievalFailureIsRecordedOnBothTimers`: retrieval throws → `rag.query.retrieval` has `error=<class>` and `rag.query` is `FAILED`.
    - `similarityRecordsEveryRetrievedChunkBeforeTheRecheck`: 3 chunks scored 0.9, 0.8, 0.7, one dropped by the re-check → summary count 3.
    - `traceCarriesTimingsAverageAndRedactedQuestion`: capture the trace passed to `QueryAuditLogger.log`: `redactedQuestion` equals the screened text, `retrievalMs >= 0`, `generationMs >= 0`, `averageSimilarity` within `1e-9` of 0.8; with retrieval off both retrieval fields are `null`; with no chunks `generationMs` is `null`.
    - `similarityFailureDoesNotChangeTheResult`: the meters mock throws → the answer is returned, one ERROR names the class, no content.
    - `observationScopeNeverLeaks` (Review Focus 5): after a normal return and after a thrown error `registry.getCurrentObservation()` is `null` on the caller's thread; 20 parallel `answer` calls on a 4-thread pool → `rag.query` count 20, and `getCurrentObservation()` is `null` on every pool thread afterwards.
  - `ContextPropagationTest` (real `GenerationService` with an `ObservingChatModel` over `ScriptedChatModel`, deadline 5 s): `generationOnTheWorkerThreadIsTaggedQuery`: a call made inside a `rag.query` observation scope, with `delay(100ms)`, runs on a thread other than the caller's and its `gen_ai.client.operation{chat}` sample is tagged `rag.pipeline=query`; `callOutsideRagQueryIsTaggedOther`.
- [ ] **Step 2: Run `./mvnw -q -Dtest='QueryObservationTest,ContextPropagationTest,QueryServiceTest' test`.** Expected: FAIL.
- [ ] **Step 3: Implement `QueryService.answer`** inside TKT-5's existing flow, changing nothing else:
  - Start `Observation.createNotStarted(QueryObservations.QUERY, observations).start()` and open its scope for the whole call. In the existing `finally`, once the outcome is decided and before the observation stops, add `lowCardinalityKeyValue("outcome", outcome.name())` (`FAILED` if the outcome is `null`), close the scope and stop it. On an exception call `observation.error(e)` first; the exception is rethrown unchanged.
  - After screening: `trace.setRedactedQuestion(screened.text())`.
  - Around the single retrieval call: a nested `QueryObservations.RETRIEVAL` observation with its own scope, `error(e)` on failure, stopped in `finally`, and `trace.setRetrievalMs(<elapsed ms from System.nanoTime>)` in the same `finally`. Retrieval off: none of this runs.
  - Straight after retrieval, before the re-check: in a `try/catch (RuntimeException)` call `similarity.record(<scores of every returned chunk>)` and `trace.setAverageSimilarity(...)` from the result (left `null` when empty); on failure log ERROR with the exception class only.
  - Around `GenerationService.generate`: `trace.setGenerationMs(<elapsed ms>)`, only when generation ran.
  - Add the new fields to `QueryTrace`. Update TKT-5's `QueryServiceTest` to pass `ObservationRegistry.NOOP` and a mock `QuerySimilarityMeters`.
  - `GenerationService`: apply the propagation above. **If `ContextPropagationTest` still sees `other`**, the accessor has no registry: set `ObservationThreadLocalAccessor.getInstance().setObservationRegistry(registry)` once in `ObservabilityConfig` (an `ObservationRegistry`-taking `@Bean` initialiser) and run again.
- [ ] **Step 4: Run the same command, then `./mvnw -q test`.** Expected: PASS everywhere (TKT-5's tests included). `./mvnw spotless:apply`.
- [ ] **Step 5: Commit.** `git commit -m "feat(observability): time the query path and propagate observations to the generation thread"`.

### Task 6 [RagCapstone]: Per-query log line (AC2)

**Files:**
- Create: `main:web/LogSafe.java`, `test:web/LogSafeTest.java`
- Modify: `main:query/QueryAuditLogger.java`, TKT-5's `test:query/QueryAuditLoggerTest.java`, TKT-5's `test:query/QueryLogContentTest.java`

**Interfaces:**
- Consumes: Task 5's `QueryTrace` fields.
- Produces: `final class LogSafe { static String escape(String s); }` (WEB-71): CR → `\r`, LF → `\n`, every other control character (U+0000–U+001F, U+007F, U+0080–U+009F), U+2028 and U+2029 → `\uXXXX` (four lowercase hex digits, a literal backslash-u text); `null` → `""`; everything else unchanged. `QueryAuditLogger.log(QueryTrace)` adds to the `query answered` line, on INFO, WARN and ERROR alike: `question` = `LogSafe.escape(trace.getRedactedQuestion())` only when it is non-null, and `retrievalMs`, `generationMs`, `averageSimilarity` each only when non-null. Every existing field stays; the security audit line is unchanged.

- [ ] **Step 1: Write the failing tests.**
  - `LogSafeTest`: `crAndLfBecomeVisibleEscapes` (`"a\r\nb"` → text `a\r\nb`); `otherControlsAndEscAreEscaped` (`"\u0000\u001b[31m\u007f"` → `\u0000\u001b[31m\u007f` as visible text); `separatorsAreEscaped` (U+0085, U+2028, U+2029); `plainTextIsUnchanged` (including Unicode letters); `nullIsEmpty`; `neverReturnsALineBreak`: for every code point 0 to 0x2029 the result contains no character below 0x20, no 0x7F–0x9F, no U+2028/U+2029.
  - `QueryAuditLoggerTest` (add to TKT-5's):
    - `answeredLineCarriesQuestionAndTimings`: trace with redacted question `what is [REDACTED:EMAIL]?`, `latencyMs` 50, `chunkCount` 3, `retrievalMs` 12, `generationMs` 30, `averageSimilarity` 0.81 → the INFO event has those key-values plus the existing ones.
    - `fieldsAreAbsentWhenTheStepDidNotRun`: `null` timings and similarity → no such key-value.
    - `questionIsEscaped`: a question with CR, LF and ESC → the `question` value holds none of them.
    - `noQuestionKeyWhenScreeningDidNotFinish`: `redactedQuestion` `null` → no `question` key; `questionSha256` and `questionLength` are still there.
    - `warnAndErrorLinesCarryTheSameFields`.
    - `securityLineStaysHashOnly`: the `ragcapstone.security` event has no `question` key and no question text.
    - Adjust `neverLogsTextOrKeys`: the marker `QUESTION-TEXT` may appear only in the `question` key-value of `query answered`; `CHUNK-TEXT`, `ANSWER-TEXT` and `RAG_KEY` still never appear.
  - Adjust TKT-5's `QueryLogContentTest` (end to end): the redacted question appears only in the `question` field of `query answered`; the original raw PII, chunk, answer and prompt text, the canary and all keys never appear; rejected (400, 422) queries have no `question` field. It runs in Task 8's verification.
- [ ] **Step 2: Run `./mvnw -q -Dtest='LogSafeTest,QueryAuditLoggerTest' test`.** Expected: FAIL.
- [ ] **Step 3: Implement** `LogSafe` and the logger change with the SLF4J fluent `addKeyValue`, as the rest of the logger already does.
- [ ] **Step 4: Run the same command.** Expected: PASS. `./mvnw spotless:apply`.
- [ ] **Step 5: Commit.** `git commit -m "feat(query): log the redacted question, timings and similarity per query"`.

### Task 7 [RagCapstone]: Admin key and Actuator exposure

**Files:**
- Create: `main:config/AdminProperties.java`, `main:config/AdminKeyConfig.java`, `main:config/AdminKeyReusedException.java`, `main:config/MissingAdminApiKeyFailureAnalyzer.java`, `main:web/AdminApiKeyFilter.java`, `test:config/AdminPropertiesTest.java`, `test:config/MissingAdminApiKeyFailureAnalyzerTest.java`, `test:web/AdminApiKeyFilterTest.java`, `test:web/AdminApiKeyEndpointTest.java`
- Modify: `src/main/resources/application.yml`, `src/main/resources/META-INF/spring.factories`, `.env.example`, `test:support/AppModeIntegrationTest.java`, `test:support/JarProcess.java`, `test:StartupFailureIT.java`, `test:ActuatorHealthDownTest.java`, `test:config/MissingGeminiKeyFailureAnalyzerTest.java`, `test:config/ApplicationYmlTest.java`, and every other test that sets `rag.ingest.api-key` or `RAG_API_KEY` (find them with `git grep -l "rag.ingest.api-key\|RAG_API_KEY" src/test`)

**Interfaces:**
- Consumes: `IngestProperties` (`rag.ingest.api-key`), the 401 envelope and message of TKT-3/TKT-5's `ApiKeyAuthFilter` (`ErrorResponse`, MDC `requestId`), `LogSafe` (Task 6), `GeminiKeyConfig` (the validator pattern).
- Produces:
  - `@ConfigurationProperties("rag.admin") @Validated record AdminProperties(@NotBlank @Size(min = 32) String apiKey)`.
  - `@Configuration(proxyBeanMethods = false) @Profile("!mcp") @EnableConfigurationProperties(AdminProperties.class) class AdminKeyConfig` with `@Bean static BeanFactoryPostProcessor adminKeyValidator(Environment)`, modelled on `GeminiKeyConfig`: binds `rag.admin` with a `ValidationBindHandler`, then throws `AdminKeyReusedException` (fixed message, no values) when `rag.admin.api-key` equals `rag.ingest.api-key`. The same class registers `FilterRegistrationBean<AdminApiKeyFilter>` for `/actuator` and `/actuator/*`, order `Ordered.HIGHEST_PRECEDENCE + 10`.
  - `MissingAdminApiKeyFailureAnalyzer extends AbstractFailureAnalyzer<Throwable>`: acts only on a `BindValidationException` named `rag.admin` or an `AdminKeyReusedException` in the cause chain, otherwise returns `null`. Description `"RAG_ADMIN_API_KEY environment variable is not set, is shorter than 32 characters, or equals RAG_API_KEY."`, action `"Set RAG_ADMIN_API_KEY to a different random value of at least 32 characters before starting the application."` Never a value. Registered in `spring.factories` after the existing analyzers.
  - `AdminApiKeyFilter(AdminProperties props, ObjectMapper mapper)` extends `OncePerRequestFilter` (not a `@Component`). The path is `UrlPathHelper.defaultInstance.getPathWithinApplication(request)`. Protected: `/actuator` and everything under it, compared case-insensitively, except exactly `/actuator/health` and `/actuator/health/**`. It fails closed: a raw request URI containing `..`, `//`, `\` or `;` under `/actuator` is protected. A protected request needs `X-API-Key` equal to the admin key (`MessageDigest.isEqual` over UTF-8 bytes); missing or wrong gives the same 401 `AUTHENTICATION_REQUIRED` body, one fixed message, nothing echoed, `meta.requestId` from the MDC. The rejection is logged at WARN with the request ID and `LogSafe.escape(path)`, never a key. The filter never reads the body or parameters. Other paths pass through.

- [ ] **Step 1: Write the failing tests.**
  - `AdminApiKeyFilterTest` (`MockHttpServletRequest`/`Response`, no Spring context):
    - `missingWrongAndIngestKeysGetTheSame401`: no header, a wrong key, and the `rag.ingest.api-key` value → identical body, status 401, code `AUTHENTICATION_REQUIRED`, no key text in the body.
    - `theAdminKeyPassesTheChain`.
    - `healthStaysOpen`: `/actuator/health`, `/actuator/health/liveness`, `/actuator/health/` → chain called with no key.
    - `everythingElseUnderActuatorNeedsTheKey`: `/actuator`, `/actuator/`, `/actuator/metrics`, `/actuator/metrics/rag.query`, `/actuator/env`, `/actuator/prometheus` → 401 without a key.
    - `otherPathsAreNotFiltered`: `/api/query`, `/api/ingest`.
    - `pathVariantsDoNotBypass` (Review Focus 1): the seven paths listed there → 401 without a key.
    - `oddKeyHeadersGetTheSame401` (Review Focus 2).
    - `rejectionLogsRequestIdAndEscapedPathButNoKey`: a path holding an encoded CR/LF is logged without a line break.
  - `AdminApiKeyEndpointTest extends AppModeIntegrationTest`: `metricsNeedsTheAdminKey` (none, wrong, the ingest key → 401 with the app envelope and `X-Request-Id`); `metricsWithTheAdminKeyIs200`; `healthIsOpenWithNoDetails` (exact body `{"status":"UP"}`); `theLinksPageNeedsTheKey`; `prometheusAndEnvAreNotExposed` (404 even with the key); `unknownMetricIs404WithTheKey`.
  - `AdminPropertiesTest` (`ApplicationContextRunner` with `AdminKeyConfig`): a missing, blank and 31-character key fail the context; a key equal to `rag.ingest.api-key` fails; the `mcp` profile starts with no key and has no `AdminProperties` bean. `MissingAdminApiKeyFailureAnalyzerTest`: the exact description and action strings for each of the three failure causes, `null` for unrelated failures, and the key text never in the analysis.
  - `StartupFailureIT` (add): `absentAdminKeyNamesTheVariable`, `shortAdminKeyNamesTheVariable`, `adminKeyEqualToRagApiKeyNamesTheVariable` (exit code not 0, output holds `RAG_ADMIN_API_KEY` and the action text, the value never appears). Give every existing case a valid admin key in its base environment, and make `JarProcess.run` remove `RAG_ADMIN_API_KEY` from the inherited environment as it does `GEMINI_API_KEY`.
  - `ApplicationYmlTest.hardeningSettingsArePresent`: the exposure is now `health,metrics`; add `adminKeyHasNoFallbackExceptEmpty` (the raw text holds `${RAG_ADMIN_API_KEY:}` once and no other `RAG_ADMIN_API_KEY` form).
- [ ] **Step 2: Run `./mvnw -q -Dtest='AdminApiKeyFilterTest,AdminApiKeyEndpointTest,AdminPropertiesTest,MissingAdminApiKeyFailureAnalyzerTest,ApplicationYmlTest' test`.** Expected: FAIL.
- [ ] **Step 3: Implement.**
  - `application.yml`: `management.endpoints.web.exposure.include: health,metrics` and `rag.admin.api-key: ${RAG_ADMIN_API_KEY:}` (first document, next to the `rag.ingest` key TKT-3 added). `.env.example`: `RAG_ADMIN_API_KEY=change-me-at-least-32-characters-long-and-different` with a comment (at least 32 characters, different from `RAG_API_KEY`, required in app mode).
  - Test support: `AppModeIntegrationTest` and `ActuatorHealthDownTest` get `rag.admin.api-key=<a 32+ character fake that differs from the ingest test key>`; `MissingGeminiKeyFailureAnalyzerTest` gets `--rag.admin.api-key=<fake>`; update every other test the `git grep` found, so each still fails or passes for its own reason.
- [ ] **Step 4: Run the same command, then `./mvnw -q test`.** Expected: PASS everywhere. Then `./mvnw -B verify -Dtest=NoSuchTest -Dsurefire.failIfNoSpecifiedTests=false -Dit.test='StartupFailureIT,McpServerIT' -Dspotless.check.skip=true`. Expected: PASS (the jar starts in `mcp` with no admin key). `./mvnw spotless:apply`.
- [ ] **Step 5: Commit.** `git commit -m "feat(web): protect /actuator metrics with RAG_ADMIN_API_KEY"`.

### Task 8 [RagCapstone]: End-to-end tests (AC1, AC2)

**Files:**
- Create: `test:observability/ObservabilityEndToEndTest.java`, `test:observability/ObservabilityLogEndToEndTest.java`

**Interfaces:**
- Consumes: Tasks 1–7, `IngestIntegrationTest`, `FakeEmbeddingConfig`, `QueryTestConfig`, `ObservingModelsConfig` (Task 3), TKT-3's `/api/ingest`, TKT-4's real retrieval, TKT-5's `/api/query` with `includeAllChunks`. Test properties: a fake `rag.ingest.api-key` and a different fake `rag.admin.api-key`. A helper `metric(name, tags...)` calls `/actuator/metrics/<name>` with the admin key and returns the measurement values. Meters accumulate across tests in one context, so tests assert differences before and after a call.

- [ ] **Step 1: Write the tests.**
  - `ObservabilityEndToEndTest` (seeded by ingesting a generated multi-page PDF through `/api/ingest`):
    - `answeredQuestionShowsEveryAc1Metric` (AC1): scripted reply `[Sources: 1]`, scripted usage 1200/40/1240, question sent with `includeAllChunks: true` so the chunk scores are read from `retrievedChunks[].score`. Then: `rag.query` `COUNT` +1 with `outcome=ANSWERED`; `rag.query.retrieval` `COUNT` +1; `gen_ai.client.operation` with `gen_ai.operation.name:embedding` and `rag.pipeline:query` +1, and with `chat` +1; `gen_ai.client.token.usage` tagged `chat`, `rag.pipeline:query` and `gen_ai.token.type` `input`/`output`/`total` +1200/+40/+1240; `rag.query.retrieval.similarity` count +N and total +sum of those scores (within `1e-9`); `rag.query.retrieval.similarity.average` equals the mean over all samples; `rag.query.percentile` answers 200 for `phi:0.5` and `phi:0.95`.
    - `everyOutcomeAddsOneRagQuerySample`: insufficient (scripted insufficient sentence), rejected (injection phrase, 422), failed (model always fails, 502) and timed out (504) each add one `rag.query` sample with the right `outcome`; the rejected one adds no retrieval, similarity or query-tagged `gen_ai` sample.
    - `ingestionEmbeddingsAreTaggedOtherAndQuestionsQuery`: right after the seed ingest the `embedding` samples are tagged `other` (and none `query`); after a question there is one more `query` sample.
    - `afterAFailedQueryTheNextIngestIsStillTaggedOther` (Review Focus 5): a 502 query, then another ingest → `other` count rises, `query` count does not.
    - `retryAttemptsAreTimedSeparately`: the fake embedding fails once (`failOnCall`) during a question → `embedding`/`query` count rises by 2.
    - `generationOnTheDeadlineExecutorIsTaggedQuery`: scripted `delay(100ms)` below the deadline → still `query`.
    - `inputVolumeAlert`: scripted input tokens 4001 → 200 response, one WARN `input volume above threshold` on `ragcapstone.security` and `rag.query.input-volume-alerts` +1; 4000 → no alert.
    - `noMetricTagCarriesTextIdsOrKeys`: a question and document name with unique markers; list every metric name, read each one's `availableTags`, and no tag value contains a marker, a document ID, chunk text, `rag.ingest.api-key` or `rag.admin.api-key`.
  - `ObservabilityLogEndToEndTest` (`OutputCaptureExtension`; the ECS console lines parsed as JSON):
    - `queryAnsweredLineHasQuestionLatencyAndChunkCount` (AC2): question `What is the refund period for jane@example.com?` → exactly one line with `message == "query answered"`, `question == "What is the refund period for [REDACTED:EMAIL]?"`, numeric `latencyMs` and `chunkCount`, plus `retrievalMs`, `generationMs`, `averageSimilarity`; the raw email, chunk text, answer text, the canary and both keys appear nowhere in the output.
    - `jsonLookalikeQuestionCannotForgeALogEntry` (Review Focus 4): a question holding `"}`, a newline, `{"message":"query answered","outcome":"FORGED"}` and U+2028 → every captured line that starts with `{` parses as one JSON object, exactly one has `message == "query answered"` for that request, none has `outcome == "FORGED"` at its top level, and the text appears only inside the `question` string.
    - `rejectedQuestionsLogTheFingerprintOnly`: 400 (over-long), 422 injection and 422 secret → no `question` key, `questionSha256` and `questionLength` present, the question text appears nowhere.
    - `retrievalOffHasNoRetrievalFields` (nested test class with `rag.query.retrieval-enabled=false`).
    - `securityLogsHoldNoQuestionText`.
- [ ] **Step 2: Run `./mvnw -q -Dtest='ObservabilityEndToEndTest,ObservabilityLogEndToEndTest,QueryLogContentTest,QueryEndpointTest' test`.** Expected: PASS if Tasks 1–7 are right; otherwise FAIL naming the integration gap. Fix the gap in the task that owns it (a missing `@Profile("!mcp")`, a bean-wiring or filter-order problem), never by loosening the test. The container needs Docker or Podman.
- [ ] **Step 3: Commit.** `git commit -m "test(observability): cover metrics and the query log end to end"`.

### Task 9 [RagCapstone]: README and final verification

**Files:**
- Modify: `README.md`

- [ ] **Step 1: Add an "Observability" section** after the section on asking questions, per the design: every metric name with what it measures and its tags (a table), and that retrieval time includes the query embedding time; example calls `curl -H "X-API-Key: $RAG_ADMIN_API_KEY" http://127.0.0.1:8080/actuator/metrics/rag.query` and `…/gen_ai.client.token.usage?tag=rag.pipeline:query&tag=gen_ai.token.type:input`; how to read averages (`TOTAL_TIME / COUNT`, or the similarity gauge) and the p50/p95 meters; the `rag.pipeline` tag and that ingestion calls appear as `other`; the alert threshold and where to change it; what the `query answered` line holds (redacted question, timings, counts, similarity) and what it never holds; that meters live in memory and reset on restart; that Spring AI's `gen_ai.*` names can change in an upgrade. Add `RAG_ADMIN_API_KEY` to the configuration table (required, at least 32 characters, different from `RAG_API_KEY`). Replace TKT-5's sentence "logs hold only the question's SHA-256 and length" (find it with `git grep -n "SHA-256" README.md`) with the new log contents.
- [ ] **Step 2: Run the whole suite.** `./mvnw verify` then `./mvnw spotless:check`. Expected: BUILD SUCCESS on both. Fix any failure in the task that owns it.
- [ ] **Step 3: Check the diff for leaks.** `git diff origin/main --stat` lists only `observability/`, `config/`, `web/`, `query/`, the listed tests, `application.yml`, `spring.factories`, `.env.example`, `pom.xml`, `THIRD_PARTY_NOTICES.md`, `README.md`, and this design and plan. `git grep -n -i "api[_-]key\s*[:=]" src/main` shows no key value. `git diff origin/main -- pom.xml` shows only the `context-propagation` line.
- [ ] **Step 4: Manual acceptance check.** This is the one step that calls the real Gemini API. With the database up and real `GEMINI_API_KEY`, `RAG_API_KEY` and `RAG_ADMIN_API_KEY` exported, run `./mvnw spring-boot:run`, ingest a small document, ask one question, then call `/actuator/metrics/gen_ai.client.token.usage?tag=rag.pipeline:query&tag=gen_ai.operation.name:chat` and `/actuator/metrics/rag.query` with the admin key. Check that Gemini reports usage (non-zero input and output tokens), that a call with the ingest key or no key gets 401, and that the console log line holds the redacted question. Record anything that differs in the PR description.
- [ ] **Step 5: Commit.** `git commit -m "docs(observability): document metrics, the admin key and the query log line"`.
