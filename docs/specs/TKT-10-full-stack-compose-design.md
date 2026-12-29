# TKT-10: Run the full stack with Docker Compose

## Summary for product

**What the customer can do**
- A new developer can start the whole system, both the answering service and its document store, with one command, by following the README from top to bottom.
- They can stop it and start it again without losing the documents they uploaded.
- They can run one test command that proves uploading, asking, listing and deleting all work, including what happens when something goes wrong.
- They can run a final quality check: 10 varied documents and 20 questions, with the results kept alongside the code.

**What they'll see**
- One example settings file that lists every setting by name with nothing filled in, and a note on what each one is for and how to make a value.
- A clear message naming the setting when one is missing, before anything starts.
- The system says it's healthy once it's up. It only starts after its document store is ready, so a first start never fails halfway.
- A README with a quick start, how to run the tests, how to run the quality checks, every setting explained, and fixes for common problems.
- A recorded result of the final quality check: each score against its target (met or missed), the 3 "can't answer" questions, how fast answers were, and how much of the answering service's capacity was used.

**Rules and limits**
- Keys and passwords come only from the developer's own settings file or environment. They are never written into the code, the example file or the built system.
- The system can only be reached from the developer's own computer.
- Uploaded documents stay until the developer deletes them or deliberately wipes the store.
- The final check must refuse all 3 questions the documents can't answer. It must also stay above the existing minimum scores (0.70 for passage relevance, 0.80 for sticking to the passages). Otherwise the check fails and the work isn't done.
- The quality targets (0.75 and 0.85) are recorded as met or missed. A miss is written up for a later piece of work, not fixed here.
- The final check needs a real Google key, so a person runs it once and records the result. The everyday tests never contact Google or any other outside service.

**Not included**
- Running the system in the cloud or on a shared server.
- A web page or screen.
- Fixing the system to reach the quality targets, if the final check misses them.
- Claude's grading as part of the final check.

**Decisions that affect the product**
- One command builds and starts everything, so a new developer doesn't need to build anything first.
- The final check reuses the existing quality measurement, grown from 6 to 10 documents, and asks a fixed list of 20 questions (17 the documents answer and 3 they don't).
- Refusing the 3 "can't answer" questions is required. The higher quality targets are recorded, not required.
- The example settings file has names only, no sample values, so nothing that looks like a password is ever copied by mistake.
- Proving that the system waits for its store and keeps data after a restart is part of the normal test run, so it is always checked.

## Context

RagCapstone is a training capstone, built to production standards and run locally. It answers from our own documents, shows where each answer came from, and says it doesn't know when the documents don't cover the question. This ticket makes the whole stack start with one command and proves the full flow works.

The ticket's acceptance criteria:
1. `docker compose up` starts the app and PGVector, and the app waits until the database is healthy.
2. Secrets come from environment variables, and an example env file lists names without values.
3. Data survives a restart.
4. Integration tests cover success and error cases of all four endpoints.
5. With 10 varied documents and 20 questions, the final check records metrics.
6. A new developer can start the full stack from the README, which explains setup, running, testing and evaluation.

Constraints carried from the ticket:
- Shared stack: Java 21, Maven, Spring Boot 3, Spring AI, Spring Data JPA, PostgreSQL with PGVector, Apache Tika.
- Generation uses `gemini-2.5-flash` at temperature 0.1, with one Gemini embedding model, reached only through Spring AI.
- Model and retrieval settings live in `application.yml`.
- API keys come from environment variables only and are never committed or logged.
- Document and chunk content is never logged.
- One backend repository.
- Cloud deployment and a web UI are out of scope.
- Success targets: context precision ≥ 0.75, faithfulness ≥ 0.85, and all 3 unanswerable questions get the refusal reply.
- The ticket assumes local, single-user use with non-confidential sample documents.

**What exists today** (snapshot `main` at `253c548`, TKT-1 and TKT-2):
- `docker-compose.yml` has only `postgres`: image `pgvector/pgvector:0.8.7-pg17`, port `127.0.0.1:5432`, the named volume `pgdata`, and the init script `docker/init/01-roles.sh`, which creates the `rag` database, the `rag_app` and `rag_readonly` roles and the `vector` extension.
- Its health check is `pg_isready -U postgres` over the Unix socket. On a first start, the official image runs the init scripts on a temporary server that listens on the socket only. So this check can say "ready" before `rag` and `rag_app` exist.
- The app runs on the host with `./mvnw spring-boot:run` and binds `server.address: 127.0.0.1`. The jar is `target/ragcapstone.jar`.
- `.env.example` holds placeholder values (`change-me-app`, `your-gemini-api-key`).

**What this builds on.** Every endpoint, the evaluation and the metrics come from approved designs that aren't merged yet:
- **TKT-3** (`docs/specs/TKT-3-embed-store-ingest-design.md`):
  - `POST /api/ingest`, the `X-API-Key` filter and `RAG_API_KEY` (at least 32 characters);
  - the `documents` and `document_chunks` tables;
  - the fake `EmbeddingModel` used in tests;
  - the 10-per-minute ingest limit.
- **TKT-4** (`docs/specs/TKT-4-retrieve-relevant-chunks-design.md`): retrieval, `rag.retrieval.top-k` (5) and `rag.retrieval.similarity-threshold` (0.75).
- **TKT-5** (`docs/specs/TKT-5-answer-with-citations-design.md`): `POST /api/query`, its refusal sentence `I don't have enough information to answer this.`, the scripted chat model used in tests, and 30 queries per minute.
- **TKT-6** (`docs/specs/TKT-6-list-delete-documents-design.md`): `GET /api/documents` (paged) and `DELETE /api/documents/{id}`, with 60 per minute shared.
- **TKT-7** (`docs/specs/TKT-7-measure-quality-ragas-design.md`):
  - `eval/ragas_eval.py`, `eval/eval-config.yml`, the hash-locked `eval/requirements.txt`;
  - the 6-document corpus and the dataset under `src/test/resources/eval/`;
  - the gate (0.70 / 0.80, refusals required), the report format, and the `rag-eval.yml` workflow;
  - the baseline under `eval/baseline/`.

  TKT-7 explicitly leaves "the final 10-document / 20-question check and the full-stack compose" to this ticket.
- **TKT-8** (`docs/specs/TKT-8-judge-answers-claude-design.md`): `ANTHROPIC_API_KEY`, read only by the script in judge mode.
- **TKT-9** (`docs/specs/TKT-9-observability-metrics-design.md`): `/actuator/metrics` behind `RAG_ADMIN_API_KEY`, and the `rag.query`, `rag.query.retrieval`, `gen_ai.client.operation`, `gen_ai.client.token.usage` and `rag.query.retrieval.similarity.average` metrics.

The ticket lists Stories 6 and 9 as dependencies. Building the final check on TKT-7 (decision 4) adds TKT-7. `/develop` for TKT-10 can start only once TKT-3 to TKT-7 and TKT-9 are merged; the base check in `/plan` brings this ticket onto that `main`. If any of these contracts differ once merged, this design needs `/spec TKT-10 --revise`.

There is no Project Context in RagCapstone (no `CLAUDE.md` or `.claude/`), so the org conventions apply. The repo already has code, so it gets no stack step (H-14). Earlier tickets followed `.claude/conventions/stack/backend/java/springboot.md` as guidance, and this one does too.

## Repos

| Order | Repo | What changes |
|---|---|---|
| 1 | RagCapstone | New `Dockerfile` and `.dockerignore`. `docker-compose.yml` gains the `app` service, a TCP database health check and optional ports. `.env.example` becomes names only. New tests: the full-API integration suite, the compose stack test, config tests and the final-check record test. Four new evaluation documents with text copies, new dataset items, and a `final-check` list in `eval/eval-config.yml`. `ragas_eval.py --final` with an app-metrics snapshot. The recorded `eval/final-check/`. The README is reorganized. Carries this design and the plan. |

SampleRepoAIDLC_FE is untouched. It is an unrelated Angular habit-tracker app, and the ticket asks for one backend repository and no web UI.

## Decisions made during design

| # | Decision | Chosen | Why |
|---|---|---|---|
| 1 | Repos touched | RagCapstone only | Human accepted the scope check. |
| 2 | Stack | No stack file: RagCapstone already has code, so H-14 doesn't apply | Existing repo. |
| 3 | Unmerged prerequisites | Build on the contracts of TKT-3 to TKT-9's approved designs | Same approach TKT-7, TKT-8 and TKT-9 took. A differing contract means `/spec TKT-10 --revise`. |
| 4 | Final check | Builds on TKT-7. Its corpus grows from 6 to 10 documents. A fixed final list of 20 questions (17 answerable + the 3 unanswerable) runs once against the compose stack, and the report is committed. TKT-7 becomes a dependency. | Human's choice over using all of TKT-7's questions, or a standalone check. |
| 5 | A missed target | The 3 refusals and TKT-7's minimum (context precision 0.70, faithfulness 0.80) are required: otherwise the check fails and the ticket isn't done. The 0.75 / 0.85 targets are recorded as met or missed. A miss is written up for a follow-up ticket, not tuned here. | Human's choice. Same rule as TKT-7. |
| 6 | Image and "one command" | **Approach A**: a multi-stage `Dockerfile` that Compose builds from source. `docker compose up --build -d` is the one command. | Human's choice over a prebuilt-jar Dockerfile (B) or buildpacks (C), which both need two commands. |
| 7 | Waiting for the database | The app uses `depends_on: postgres: condition: service_healthy`. The postgres check becomes TCP `pg_isready -h 127.0.0.1 -U rag_app -d rag` with a start period. | The socket check can pass while the init script still runs. TCP only answers once init has finished and the real server listens. Human accepted section 1. |
| 8 | Network exposure | Both services published on `127.0.0.1` only. Inside the container the app binds `0.0.0.0` (`SERVER_ADDRESS`); `application.yml` keeps `127.0.0.1` for host runs. | TKT-1's loopback-only rule. Without the override, the container's app would be unreachable. Human accepted section 1. |
| 9 | Database settings in Compose | Compose sets the app's `DB_URL` (`postgres` service), `DB_USERNAME` (`rag_app`) and `DB_PASSWORD` (`${RAG_APP_PASSWORD}`) | With Compose there is no need to keep `DB_PASSWORD` equal to `RAG_APP_PASSWORD` by hand. Human accepted section 1. |
| 10 | Secrets (AC2, DATA-28) | Every secret enters Compose as `${VAR:?…}`, so an empty or missing value stops `up`, naming it. None are in the image, the Dockerfile or the repo. `.env.example` lists every variable with an empty value. | AC2's "names without values", and fail closed. Human accepted section 1. |
| 11 | Host ports | Optional `RAG_APP_PORT` (default 8080) and `RAG_DB_PORT` (default 5432), documented in the README and not in `.env.example` | Lets the compose test run beside a developer's stack. Agent's call, accepted in section 1. |
| 12 | Restart policy | None | Local developer stack. Agent's call, accepted in section 1. |
| 13 | MCP server | Unchanged: still a host process over stdio, reaching the database on `127.0.0.1:${RAG_DB_PORT}` | Claude Code starts it as a child process; it doesn't belong in Compose. |
| 14 | Integration tests (AC4) | One `@SpringBootTest` suite over real HTTP against Testcontainers PGVector, with TKT-3's fake embedding model and TKT-5's scripted chat model | The conventions forbid tests calling real external services. The real Gemini path is covered by the final check. Human accepted section 2. |
| 15 | Proving AC1 and AC3 | A compose stack test builds the image and runs the real `docker-compose.yml` under its own project name and free ports, in the default `./mvnw verify` | Always checked, not left to a manual step. Costs a few minutes on the first build. Human accepted section 2. |
| 16 | Persistence test data | A `documents` row written with `psql` as `rag_app`, then `down` (no `-v`) and `up`, then `GET /api/documents` | A real upload needs Gemini. This still proves the volume and the app reading it. Human accepted section 2. |
| 17 | Final question list | `final-check.questions` in `eval/eval-config.yml`: 20 ids, 17 answerable (at least 6 `direct`, at least 5 `multi_chunk`) plus the 3 `unanswerable`. Every one of the 10 documents is used by at least one. | Human accepted section 3. |
| 18 | New corpus documents | 4 fictional documents, one each of PDF, DOCX, PPTX and HTML, each with a text copy. The corpus is then 3 PDF, 2 DOCX, 2 PPTX and 3 HTML. | "10 varied documents" covering every supported type. Human accepted section 3. |
| 19 | Metrics recorded (AC5) | The RAGAS scores, targets, gate and refusals from TKT-7's report, plus an app-metrics snapshot read from TKT-9's `/actuator/metrics` after the run. `RAG_ADMIN_API_KEY` is required in `--final` mode. | AC5 says "metrics are recorded", and TKT-9 exists to measure exactly this path. Human accepted section 3. |
| 20 | Who records the final run | A developer, or the coding agent when a real Gemini key is available, from a fresh compose stack. A Java test asserts the record exists and passed. | Needs a real key. The test makes a failing check block the ticket (decision 5). Human accepted section 3. |
| 21 | TKT-7 baseline and CI | CI's `rag-eval` ingests all 10 documents. The 6-document baseline files aren't re-recorded; the README says they predate the larger corpus. | Agent's call, accepted in section 3. Re-recording is follow-up work. |
| 22 | Claude judge | Not part of the final check | Agent's call, accepted in section 3. TKT-8 stays on-demand and informational. |
| 23 | Dependencies (OSS rules) | No new Maven or Python dependency. Testcontainers (already a test dependency) runs the compose test. The Docker base images (Eclipse Temurin JDK 21 and JRE 21) are runtimes, not manifest dependencies, pinned by digest. | OSS-14. The plan confirms the compose support is in the existing Testcontainers artifact; if it isn't, it drives the `docker compose` CLI from the test instead of adding a library. |
| 24 | `.env.example` and TKT-8 | `ANTHROPIC_API_KEY` is listed with an empty value, unlike TKT-8's planned placeholder | AC2 applies to the whole file. |

## Architecture

```
Developer shell
  cp .env.example .env   (fill values)
  docker compose up --build -d
        │
        ▼
docker-compose.yml (project network)
  ┌──────────────────────────────────────┐      ┌──────────────────────────────────────┐
  │ postgres  pgvector/pgvector:0.8.7    │◀─────│ app  built from ./Dockerfile         │
  │  init script (first start only)      │ JDBC │  java -jar ragcapstone.jar (non-root) │
  │  healthcheck: TCP pg_isready rag_app │ 5432 │  SERVER_ADDRESS=0.0.0.0               │
  │  volume pgdata                       │      │  depends_on: service_healthy          │
  │  127.0.0.1:${RAG_DB_PORT:-5432}      │      │  healthcheck: /actuator/health        │
  └──────────────────────────────────────┘      │  127.0.0.1:${RAG_APP_PORT:-8080}      │
            ▲                                    └──────────────────────────────────────┘
            │ 127.0.0.1                                   ▲ HTTP 127.0.0.1
  rag-debug MCP server (host, stdio, unchanged)           │
                                         curl / eval/ragas_eval.py [--final] / tests

Dockerfile
  stage build: eclipse-temurin 21 JDK ── ./mvnw -B dependency:go-offline, then package -DskipTests
  stage run:   eclipse-temurin 21 JRE ── non-root user, COPY target/ragcapstone.jar, EXPOSE 8080

./mvnw verify
  ├─ existing unit and Testcontainers tests (TKT-1 … TKT-9)
  ├─ ApiEndToEndIT        (Testcontainers PGVector, fake embedding, scripted chat, real HTTP)
  ├─ ComposeStackIT       (builds the image, runs docker-compose.yml under its own project and ports)
  └─ config and record tests (.env.example, compose, Dockerfile, eval/final-check)
```

Nothing changes in the application's request path. There are no new endpoints, tables or migrations.

## Components

### RagCapstone

**Container image**
- **`Dockerfile`** (new, repo root), two stages:
  1. `build`, from `eclipse-temurin:21-jdk` pinned by digest:
     - copy `mvnw`, `.mvn/` and `pom.xml`, then `./mvnw -B dependency:go-offline`, so dependencies are a cached layer;
     - copy `src/`, then `./mvnw -B -DskipTests package` (tests run in `./mvnw verify`, not in the image build).
  2. `run`, from `eclipse-temurin:21-jre` pinned by digest:
     - create a non-root user and group, and `USER` it;
     - copy only `target/ragcapstone.jar` as `/app/app.jar`;
     - `EXPOSE 8080`;
     - `ENTRYPOINT ["java", "-jar", "/app/app.jar"]` (exec form).

  No `ENV` or `ARG` carries a secret or a default credential (DATA-28, DATA-39). The plan picks the exact image tags and digests, and whether the run image needs a small HTTP client for the health check or uses a Java-based probe. It never installs extra packages it doesn't need.
- **`.dockerignore`** (new): `.env`, `.env.*` (keeping `!.env.example`), `target/`, `.git/`, `logs/`, `eval/.venv/`, `eval/out/`, `.idea/`, `.vscode/`, `*.pem`, `*.key`, `*.p12`, `*.jks`, `*.crt`.

**Compose**
- **`docker-compose.yml`**:
  - `postgres` (changed):
    - ports `127.0.0.1:${RAG_DB_PORT:-5432}:5432`;
    - health check `pg_isready -h 127.0.0.1 -U rag_app -d rag` with `interval: 5s`, `timeout: 5s`, `retries: 10` and a `start_period` (the plan sizes it, e.g. 30 s);
    - everything else is unchanged: image, variables (`${…:?}`), volume and init mount.
  - `app` (new):
    - `build: .`, `image: ragcapstone:local`;
    - `depends_on: { postgres: { condition: service_healthy } }`;
    - ports `127.0.0.1:${RAG_APP_PORT:-8080}:8080`;
    - environment:
      - `DB_URL: jdbc:postgresql://postgres:5432/rag`, `DB_USERNAME: rag_app`, `DB_PASSWORD: ${RAG_APP_PASSWORD:?set RAG_APP_PASSWORD in .env}`;
      - `GEMINI_API_KEY: ${GEMINI_API_KEY:?set GEMINI_API_KEY in .env}`;
      - `RAG_API_KEY: ${RAG_API_KEY:?set RAG_API_KEY in .env}`;
      - `RAG_ADMIN_API_KEY: ${RAG_ADMIN_API_KEY:?set RAG_ADMIN_API_KEY in .env}`;
      - `SERVER_ADDRESS: 0.0.0.0`;
    - health check on `http://127.0.0.1:8080/actuator/health` inside the container, with a `start_period` long enough for Flyway and startup;
    - no `restart` policy.
  - `volumes: pgdata` (unchanged).
- **`application.yml`**: unchanged. `server.address: 127.0.0.1` stays the default for host runs; the container overrides it through Spring's relaxed binding.

**Environment file**
- **`.env.example`**: every variable that Compose, the app, the MCP server or the evaluation reads, each as `NAME=` with an empty value. Grouped with comments: what it is, who reads it, rules (e.g. "at least 32 characters", "different from RAG_API_KEY"), and how to generate one (`openssl rand -hex 32`). The variables:
  - Compose: `POSTGRES_PASSWORD`, `RAG_APP_PASSWORD`, `RAG_READONLY_PASSWORD`;
  - app: `GEMINI_API_KEY`, `RAG_API_KEY`, `RAG_ADMIN_API_KEY`;
  - app on the host only: `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`;
  - MCP server: `MCP_DB_USERNAME`, `MCP_DB_PASSWORD`;
  - evaluation: `ANTHROPIC_API_KEY` (judge mode only).

  The non-secret host values (`DB_URL`, `DB_USERNAME`, `MCP_DB_USERNAME`) are left empty too, and the comments give their usual value (e.g. `jdbc:postgresql://127.0.0.1:5432/rag`, `rag_app`). `RAG_APP_PORT` and `RAG_DB_PORT` are optional and documented in the README only.

**Tests** (details under Testing)
- `src/test/java/com/ragcapstone/api/ApiEndToEndIT.java`: the full-API suite.
- `src/test/java/com/ragcapstone/stack/ComposeStackIT.java`: the compose stack test, with a small helper that generates the secrets into a temp env file and picks free ports.
- `src/test/java/com/ragcapstone/stack/StackConfigTest.java`: checks `.env.example`, `docker-compose.yml`, the `Dockerfile` and `.dockerignore`.
- `src/test/java/com/ragcapstone/eval/FinalCheckRecordTest.java`: checks the recorded final check.
- TKT-7's `EvalDatasetTest` is extended for the 10-document corpus and the final list.

**Evaluation**
- **`src/test/resources/eval/documents/`**: 4 new fictional documents about the same made-up company, for example:
  - `security-policy.pdf`, multi-page;
  - `expense-policy.docx`;
  - `support-process.pptx`;
  - `release-notes.html`.

  The plan picks the topics and file names, and produces the binaries the way TKT-7's plan does. Each document gets a text copy in `documents-text/<name>.md`. TKT-7's content rules apply: neutral text, no personal data, `example.com` addresses only, no secret-like strings, nothing instruction-like.
- **`src/test/resources/eval/eval-dataset.json`**: new reviewed items (`reviewed: true`):
  - at least one `direct` question per new document;
  - at least one `multi_chunk` question spanning an old and a new document.

  TKT-7's counts and rules still hold for the whole set.
- **`eval/eval-config.yml`**: a new block:
  ```yaml
  final-check:
    questions: [ q01, q04, … ]      # exactly 20 ids: 17 answerable + the 3 unanswerable
    expected-documents: 10
  ```
- **`eval/ragas_eval.py`**: new `--final` flag:
  1. Validates the `final-check` block:
     - exactly 20 known, unique ids: 17 answerable (at least 6 `direct`, at least 5 `multi_chunk`) and all 3 `unanswerable`;
     - every corpus document named by at least one of them;
     - the corpus folder holds exactly `expected-documents` files;
     - `RAG_ADMIN_API_KEY` is set.

     Anything wrong → exit 2 with a short reason, naming a variable never its value.
  2. Ingests all 10 documents, as TKT-7 does.
  3. Asks only the 20 questions, then scores, refusal-checks and gates exactly as TKT-7 does: gate 0.70 / 0.80 plus all 3 refused; the 0.75 / 0.85 targets reported.
  4. After the last question, reads the app-metrics snapshot (see Interfaces) from `GET <base-url>/actuator/metrics/<name>` with `X-API-Key: RAG_ADMIN_API_KEY`. It uses the same loopback-only base URL and the HTTP client already in the script. A failed metrics read is recorded as `appMetrics.error` (exception class or HTTP status only) and makes the run exit 2. Scores without metrics would not meet AC5.
  5. Writes TKT-7's report with the extra fields under Interfaces.

  `--final` can't be combined with `--skip-ingest` or `--judge`. `--self-test` gains `--final` cases, network-free: the list validation, the expected-documents check, the metrics parsing, a missing admin key, and that no text fields are added.
- **`eval/final-check/final.json`**: the committed report of the recorded run.
- **`eval/final-check/README.md`**: a results table with:
  - each metric against its target, met or missed;
  - the gate thresholds and result, and refusals (3/3);
  - the app-metrics snapshot;
  - the commit, date, judge model and RAGAS version.

  It also has two or three plain sentences on what the result shows. When a target is missed, a "Follow-up needed" paragraph names the metric and the gap, for a later ticket. No question, answer or document text.
- **`.github/workflows/rag-eval.yml`** (TKT-7): two small changes, because Compose now checks every required variable for the whole file and the new `app` service would take port 8080. It now ingests the 10-document corpus.
  - Step 3 also generates and masks `RAG_ADMIN_API_KEY` (`openssl rand -hex 32`, different from `RAG_API_KEY`) and exports it.
  - Step 4 becomes `docker compose up -d --wait postgres`, with `GEMINI_API_KEY` from the secret set on that step so the file's checks pass. No `app` container starts, because the workflow runs the jar.
  - Step 5 (`java -jar`) also gets `RAG_ADMIN_API_KEY`.
  - TKT-7's `RagEvalWorkflowTest` stays valid (its `docker compose up -d --wait` check is still met); one assertion is added: step 4 names only `postgres`, and `RAG_ADMIN_API_KEY` is generated.
  - Where TKT-7 or TKT-9 has already merged one of these changes, only what is missing is added.
- **`eval/baseline/README.md`** (TKT-7): one line saying the baseline was recorded on the 6-document corpus, before TKT-10, and isn't directly comparable to runs on 10.

**README**
- **`README.md`**, reorganized so a new developer can follow it top to bottom. Every existing section from TKT-1 to TKT-9 is kept and moved into this order:
  1. **What this is**: two sentences, unchanged.
  2. **Prerequisites**: Docker with Compose v2 (or Podman with a Compose provider), and a Google Gemini API key. JDK 21 is needed only for running on the host and for the tests, and Python 3.12 only for evaluation.
  3. **Quick start**:
     - `cp .env.example .env`, then fill each value (`openssl rand -hex 32` for passwords and keys; Bash and PowerShell shown);
     - `docker compose up --build -d`;
     - `curl http://127.0.0.1:8080/actuator/health` → `{"status":"UP"}`;
     - a first upload (`curl -F file=@… -H "X-API-Key: …" …/api/ingest`), a first question (`…/api/query`), and the list and delete calls;
     - `docker compose logs app`;
     - stop with `docker compose down`, where data is kept; reset with `docker compose down -v`, where everything is deleted and the init script runs again on the next start.
  4. **Running the app on the host** (for development): today's export-and-`./mvnw spring-boot:run` flow, with the database still in Compose (`docker compose up -d postgres`).
  5. **API**: the four endpoints, their keys and limits, linking to each design.
  6. **Tests**:
     - `./mvnw verify`: what it runs, including the full-API suite and the compose test; that it needs a container runtime with Compose; how long the first image build takes; and that no test calls Gemini;
     - `./mvnw spotless:check`.
  7. **Evaluation**: TKT-7's RAGAS section, TKT-8's Claude judge section, and a new **Final check** subsection: the procedure (fresh stack, `.venv`, `python eval/ragas_eval.py --final --label final --out eval/final-check/final.json`, update `eval/final-check/README.md`), what is required (refusals, 0.70 / 0.80) and what is only recorded (0.75 / 0.85), and a link to the latest result.
  8. **Project MCP server**: unchanged.
  9. **Observability**: TKT-9's section, unchanged.
  10. **Configuration**: one table of every variable (who reads it: Compose, app, app on host, MCP, evaluation, CI), plus `RAG_APP_PORT` and `RAG_DB_PORT`, plus the `rag.*` settings links.
  11. **Troubleshooting**:
      - a port already in use (set `RAG_APP_PORT` or `RAG_DB_PORT`);
      - "set X in .env" errors;
      - the init script only running on an empty volume (`down -v` to reset);
      - the app reporting DOWN (check `docker compose logs postgres`);
      - a Podman note.

## Interfaces

RagCapstone is the only touched repo, so there's no interface between repos. What this ticket uses and provides:

**Uses, from other tickets' designs (unchanged):**
- `POST /api/ingest` (TKT-3): multipart part `file`, header `X-API-Key`. `201` (new) or `200` (replaced) with `data.documentId`, `documentName`, `chunkCount`, `quarantinedChunkCount`, `replaced` and `latencyMs`. Errors: 400 `VALIDATION_ERROR`, 401 `AUTHENTICATION_REQUIRED`, 413 `FILE_TOO_LARGE` or `DOCUMENT_TOO_LARGE`, 415 `UNSUPPORTED_MEDIA_TYPE` or `UNSUPPORTED_FILE_TYPE`, 422 `UNREADABLE_DOCUMENT`, `EMPTY_DOCUMENT`, `DOCUMENT_QUARANTINED` or `STORAGE_QUOTA_EXCEEDED`, 429 `RATE_LIMITED` (10 per minute).
- `POST /api/query` (TKT-5): body `{"question": string, "includeAllChunks": boolean?}`, header `X-API-Key`. `200` with `data.answer`, `data.sources[]`, `data.latencyMs` and, when asked, `data.retrievedChunks[]`; the refusal is exactly `I don't have enough information to answer this.` with `sources: []`. Errors: 400 `VALIDATION_ERROR` or `MALFORMED_REQUEST`, 401, 415, 422 `QUERY_REJECTED` or `SECRET_IN_QUESTION`, 429 (30 per minute), 502 `EMBEDDING_SERVICE_ERROR` or `GENERATION_SERVICE_ERROR`, 504 `GENERATION_TIMEOUT`, 500 `INTERNAL_ERROR`.
- `GET /api/documents?page&pageSize` and `DELETE /api/documents/{id}` (TKT-6), header `X-API-Key`:
  - the list is paged (default 20, max 100), newest first;
  - delete returns `204`;
  - errors: 400 `VALIDATION_ERROR`, 401, 404 `NOT_FOUND` (delete), 429 (60 per minute shared), 500.
- All errors use the org envelope `{ "error": { "code", "message", "details" }, "meta": { "requestId" } }` with an `X-Request-Id` header.
- `GET /actuator/health` (TKT-1): public, `{"status":"UP"}` or `503 {"status":"DOWN"}`.
- `GET /actuator/metrics/{name}` (TKT-9), header `X-API-Key: <RAG_ADMIN_API_KEY>`, standard Actuator JSON. The names read: `rag.query`, `rag.query.retrieval`, `gen_ai.client.operation`, `gen_ai.client.token.usage`, `rag.query.retrieval.similarity.average`, and the p95 percentile series. The plan maps the exact percentile metric names and tags onto the merged TKT-9 code.
- TKT-7's `ragas_eval.py` CLI, `eval-config.yml`, dataset schema and report; the `documents` table (TKT-3) for the persistence test row.

**Provides: the one-command stack.** `docker compose up --build -d` with a filled `.env`:
- The app is on `http://127.0.0.1:${RAG_APP_PORT:-8080}` and PostgreSQL on `127.0.0.1:${RAG_DB_PORT:-5432}`.
- `docker compose ps` shows both services healthy.
- `docker compose down` keeps data, and `down -v` removes it.

**Provides: environment variables.** No new variable the app reads. New, optional and Compose-only: `RAG_APP_PORT` (default 8080) and `RAG_DB_PORT` (default 5432). Compose requires `POSTGRES_PASSWORD`, `RAG_APP_PASSWORD`, `RAG_READONLY_PASSWORD`, `GEMINI_API_KEY`, `RAG_API_KEY` and `RAG_ADMIN_API_KEY`. The script in `--final` mode also needs `RAG_ADMIN_API_KEY`.

**Provides: `ragas_eval.py --final`.**
```
python eval/ragas_eval.py --final [--base-url http://127.0.0.1:8080] [--label final] [--out FILE]
```
Exit codes as TKT-7: 0 gate passed, 1 gate failed, 2 error. The report is TKT-7's, plus:
```json
{
  "questionSet": "final",
  "corpus": { "documents": 10, "byType": { "pdf": 3, "docx": 2, "pptx": 2, "html": 3 } },
  "dataset": { "version": 1, "answerable": 17, "unanswerable": 3 },
  "appMetrics": {
    "readAt": "2026-12-29T10:00:00Z",
    "query": { "count": 20, "meanMs": 2310, "maxMs": 4900, "p95Ms": 4100 },
    "retrieval": { "meanMs": 420 },
    "embedding": { "meanMs": 180 },
    "generation": { "meanMs": 1650 },
    "tokens": { "input": 51200, "output": 4300 },
    "averageSimilarity": 0.82,
    "error": null
  }
}
```
- `appMetrics` figures are cumulative since the app started. The procedure starts the stack fresh, so they cover the final run's queries, plus the ingest embeddings, which are tagged `rag.pipeline: other` and left out of `embedding` and `tokens`.
- No field holds question, answer, chunk or prompt text.
- On exit 2 before scoring, the report is TKT-7's error shape with `"questionSet": "final"`.

**Provides: `eval/final-check/`**: `final.json` (the report above) and `README.md` (the results table).

## Data flow

**Starting the stack**
1. The developer copies `.env.example` to `.env` and fills it. Compose reads `.env`; any required value that is empty or missing stops `up` with "set X in .env".
2. `docker compose up --build -d` builds the image (Maven inside the build stage), then starts `postgres`.
3. On an empty volume, the init script creates `rag`, `rag_app`, `rag_readonly` and `vector` on a socket-only temporary server. The TCP health check fails until the real server starts listening after init, then passes.
4. Compose starts `app` only once `postgres` is healthy. The app binds `0.0.0.0:8080` inside the container, connects to `postgres:5432` as `rag_app`, applies Flyway, and reports `UP`. Compose marks it healthy.
5. The developer calls the API on `127.0.0.1:8080`. Documents and chunks are written to PostgreSQL, whose files live in `pgdata`.
6. `docker compose down` removes the containers and keeps `pgdata`. The next `up` skips init (the volume isn't empty), and the data is there.

**Final check**
1. Fresh stack (`down -v`, `up --build -d`), `eval/.venv` set up, `GEMINI_API_KEY`, `RAG_API_KEY` and `RAG_ADMIN_API_KEY` exported.
2. `ragas_eval.py --final` validates, ingests the 10 documents, asks the 20 questions, scores the 17 answerable with RAGAS (Gemini judge), checks the 3 refusals, reads the app metrics, computes the gate and targets, and writes the report.
3. The developer commits `final.json` and updates `eval/final-check/README.md`, including a follow-up note for any missed target.

**Sensitive data (DATA-02).** This ticket introduces no new personal or regulated data. The new documents and questions are fictional and reviewed.

| Where | What it holds |
|---|---|
| `.env` (developer's machine, git-ignored, never in the image) | Database passwords, Gemini, app, admin and Anthropic keys |
| Compose environment (container) | The app's DB password and keys, at runtime only |
| Image | The jar only: no secrets, no `.env` |
| `pgdata` volume | Documents and chunks, as TKT-3 describes. Its retention is the developer's (`down -v`) |
| Repo | Fictional documents, text copies, questions, reports with scores and counts only |
| Test runs | Generated throw-away secrets and an obviously fake Gemini key, in a temp file deleted afterwards |
| Gemini (via the app, and as the judge) | Fictional corpus text and questions only, as TKT-3, TKT-5 and TKT-7 describe |

Nothing new is stored that needs a retention period (DATA-03).

## Error handling

- **Missing setting**: Compose's `${VAR:?set VAR in .env}` stops `up` before any container starts, naming the variable. The app's own failure analyzers (TKT-1, TKT-3, TKT-9) still catch a key that is set but invalid, such as one that is too short, naming the variable and never the value. The app container then exits; `docker compose ps` and `logs app` show why.
- **Database not ready**: the app doesn't start until `postgres` is healthy. If postgres never becomes healthy (wrong password in a reused volume, init failure), `up` reports the dependency failed. The README's troubleshooting covers it.
- **Database lost while running**: unchanged. Health returns `503 DOWN` (TKT-1), and Compose marks the app unhealthy.
- **Port in use**: Compose fails to bind. The README points to `RAG_APP_PORT` or `RAG_DB_PORT`.
- **Image build failure**: shown by `docker compose up --build`. Nothing starts.
- **`--final` errors**: an invalid final list, a missing admin key, the wrong document count, an ingest failure or a metrics read failure → exit 2 with a short reason. Scoring and query errors are handled as TKT-7 does. Nothing prints keys or content.
- **Compose test**: always runs `down -v` for its own project in a `finally` or after-all step, even on failure, and removes its temp env file. It never touches the developer's own project or volume. On failure, it attaches `docker compose logs` output to the assertion message. Those logs hold no keys or content, per TKT-3, TKT-5 and TKT-9.

## Testing

### RagCapstone

No test calls Gemini or any outside service, and every key in a test is an obviously fake, generated value (DATA-37, DATA-38). `./mvnw verify` and `./mvnw spotless:check` must pass. `verify` needs a container runtime with Compose, as it already does for Testcontainers.

- **AC4: full-API suite** (`api/ApiEndToEndIT`, `@SpringBootTest(webEnvironment = RANDOM_PORT)`, Testcontainers PGVector, TKT-3's fake `EmbeddingModel`, TKT-5's scripted `ChatModel`, real HTTP with `X-API-Key`):
  - `POST /api/ingest`:
    - 201 for a new name, 200 when the same name replaces it;
    - 400 with no `file` part, 401 with no key or a wrong key;
    - 413 `FILE_TOO_LARGE`, 415 `UNSUPPORTED_FILE_TYPE`;
    - 422 `UNREADABLE_DOCUMENT` and `DOCUMENT_QUARANTINED`;
    - 429 `RATE_LIMITED` with `Retry-After` (injected clock, no sleeps).
  - `POST /api/query`:
    - 200 with an answer and sources, and 200 with the exact refusal sentence and `sources: []`;
    - 200 with `includeAllChunks: true`, which returns `retrievedChunks`;
    - 400 for a blank question and for an unknown field, 401;
    - 422 `QUERY_REJECTED` and `SECRET_IN_QUESTION`;
    - 429;
    - 502 `GENERATION_SERVICE_ERROR` when the scripted model fails.
  - `GET /api/documents`: 200 paged with `pagination`, 200 empty, 400 for `pageSize=101`, 401.
  - `DELETE /api/documents/{id}`: 204, then 404 on a second delete; 404 for an unknown id; 400 for a malformed id; 401.
  - End-to-end flow:
    1. Ingest two documents; the list shows both.
    2. A query cites the first.
    3. Delete the first.
    4. The same query no longer returns its chunks.
    5. The list shows one.
  - Every error response uses the org envelope, carries `X-Request-Id`, and contains no stack trace, key or document text.
- **AC1 and AC3: compose stack** (`stack/ComposeStackIT`):
  - Setup: generate the three database passwords, `RAG_API_KEY` and `RAG_ADMIN_API_KEY` (random, at least 32 characters) and a fake `GEMINI_API_KEY` (`test-…`) into a temp env file. Pick two free ports. Run the repo's `docker-compose.yml` under project name `ragcapstone-it-<random>` with `--build`.
  - AC1:
    - on the fresh volume, `app` reaches healthy and `/actuator/health` returns `{"status":"UP"}` within a set timeout;
    - the app container started after `postgres` became healthy (container state and health timestamps);
    - the app log has no database connection failure.
  - AC3:
    1. Insert one `documents` row with `psql` as `rag_app` inside the `postgres` container.
    2. `GET /api/documents` lists it.
    3. `down` without `-v`, then `up`.
    4. Wait for healthy; `GET /api/documents` still lists it.
  - Cleanup: `down -v` for the test project, and delete the temp env file, always.
  - The plan picks Testcontainers' Compose support or the `docker compose` CLI, and the timeouts.
- **AC2: stack config** (`stack/StackConfigTest`, parses the files):
  - `.env.example`:
    - every line is a comment, blank, or `NAME=` with nothing after `=`;
    - it lists every variable that `docker-compose.yml` references (except the optional `RAG_APP_PORT` and `RAG_DB_PORT`) and every `${VAR}` in `application.yml` and `application-mcp.yml`, plus `ANTHROPIC_API_KEY`.
  - `docker-compose.yml`:
    - every secret variable is used as `${VAR:?…}`;
    - `app` has `depends_on.postgres.condition: service_healthy`;
    - the postgres health check uses `-h 127.0.0.1` and `-d rag`;
    - every published port starts with `127.0.0.1:`;
    - no literal password or key values.
  - `Dockerfile`: a `USER` that isn't root in the final stage, no `ENV` or `ARG` whose name looks like a secret, base images pinned by digest, exec-form `ENTRYPOINT`.
  - `.dockerignore`: lists `.env` and `target/`.
  - `application.yml`: still has no secret literals (TKT-1's existing test).
- **AC5: final check**:
  - `ragas_eval.py --self-test` (in CI, as TKT-7) gains `--final` cases, network-free:
    - a valid list passes;
    - 19 or 21 ids, a duplicate, an unknown id, a missing unanswerable, or an unused document each exit 2;
    - the wrong corpus count exits 2;
    - a missing `RAG_ADMIN_API_KEY` exits 2;
    - fake Actuator responses are parsed into `appMetrics`, and a failed metrics read exits 2;
    - `--final` with `--skip-ingest` or `--judge` exits 2;
    - the report has no text fields.
  - `eval/EvalDatasetTest` (TKT-7, extended):
    - the corpus has 10 documents (3 PDF, 2 DOCX, 2 PPTX, 3 HTML), each with a text copy;
    - the new items meet TKT-7's rules;
    - `final-check.questions` has 20 unique known ids: 17 answerable (at least 6 `direct`, at least 5 `multi_chunk`) and all 3 unanswerable, covering all 10 documents;
    - the new files pass TKT-2's PII, secret and injection checks.
  - `eval/FinalCheckRecordTest`:
    - `eval/final-check/final.json` exists and parses, with `questionSet: "final"`, 10 documents, 17 + 3 questions, `gate.passed: true`, 3/3 refused, and a non-null `appMetrics` with no `error`;
    - `eval/final-check/README.md` exists and states, for each target, met or missed;
    - if a target is missed, the README has a "Follow-up needed" section.
- **AC6: README**: `stack/ReadmeTest` checks that the Quick start, Running the app on the host, Tests, Evaluation (with Final check), Configuration and Troubleshooting sections exist. It also checks that every variable in `.env.example` appears in the Configuration table. The real check is a reviewer following the Quick start on a clean machine (by hand, below).
- **By hand (not CI)**:
  - following the README's Quick start from a fresh clone on a clean machine (Docker, and Podman where available);
  - the recorded final run;
  - one restart with real documents.

## Out of scope

- Cloud deployment, a shared server, or production hardening such as TLS, a reverse proxy or orchestration (ticket).
- A web UI (ticket).
- Tuning settings or prompts to reach the 0.75 / 0.85 targets (decision 5); a miss becomes a follow-up ticket.
- Re-recording TKT-7's baseline on the 10-document corpus (decision 21).
- Claude judge scores in the final check (decision 22).
- Running the final check in CI or on a schedule: it is recorded once by a person.
- Putting the MCP server in Compose (decision 13).
- A restart policy, resource limits or log rotation for the containers (decision 12).
- Publishing the image to a registry.
- Any change to SampleRepoAIDLC_FE.

## Amendments

- 2026-12-29 — Components, Evaluation (`.github/workflows/rag-eval.yml`): TKT-7's workflow also generates `RAG_ADMIN_API_KEY`, starts only `postgres`, and passes the admin key to the jar; it was "no change" before (planning)
