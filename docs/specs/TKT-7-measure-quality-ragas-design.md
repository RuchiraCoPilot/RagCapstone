# TKT-7: Measure quality with RAGAS

## Summary for product

**What the customer can do**
- Run one command that asks the system a fixed set of test questions and scores how good the answers are.
- Get the same scoring automatically whenever someone proposes a change to the parts of the system that find passages or write answers. The change is flagged if quality drops too far.
- Ask Claude Code to run the evaluation and report the scores, without leaving the editor.
- Compare how the system does with different settings (how many passages it looks at, and how much neighbouring passages overlap), using a recorded starting point.

**What they'll see**
- A short report with three scores between 0 and 1:
  - how relevant the passages found are;
  - how well the answer sticks to those passages;
  - how well the answer addresses the question.
- Whether each score reaches its quality target, and whether the automatic check passed or failed.
- A per-question breakdown by question number and type, so weak spots are easy to find. It shows scores and counts only, never the text of questions, answers or documents.
- A red check on a proposed change when quality falls below the minimum, or when the system answers a question it should have refused.
- A written comparison of the four recorded setting combinations, kept with the code.

**Rules and limits**
- The test set has at least 20 reviewed questions about a small set of made-up company documents (PDF, Word, PowerPoint and web page). It mixes simple lookups with questions that need several passages. It also has 3 questions the documents don't answer.
- Those 3 questions must get the system's "I don't have enough information to answer this." reply. If any of them gets a real answer, the check fails.
- The automatic check fails below 0.70 for passage relevance or 0.80 for sticking to the passages.
- The quality targets are 0.75 and 0.85. They're reported but don't block anything. If the system misses them, this work records that, and fixing it is a later piece of work.
- Google's Gemini does the scoring. The test documents are made up and contain no personal details.
- The check runs only on changes from this repository's own people, because it needs a private key. A change from outside has to be run by a maintainer.
- The recorded comparison is made by a developer on their own machine, following written steps.

**Not included**
- Scoring by Claude (the next story).
- Changing how passages are ranked.
- Changing the system's settings to reach the targets.
- Making the check mandatory before a change can be accepted.

**Decisions that affect the product**
- Missing a quality target is recorded and reported, not fixed in this work.
- The 3 "can't answer" questions are checked separately and must be refused, or the check fails.
- Passage relevance is judged by Gemini against the expected answer, not by matching exact text.
- The test documents are written for this purpose and reviewed with the change.
- The settings comparison is recorded by a developer locally, not by the automatic check.
- Reports never contain question, answer or document text, so nothing from the documents leaks into build logs.

## Context

RagCapstone is a training capstone, built to production standards and run locally. It answers from our own documents, shows where each answer came from, and says it doesn't know when the documents don't cover the question. This ticket adds a repeatable quality measurement using RAGAS, so retrieval and answer quality can be tracked and regressions caught.

The ticket fixes the stack and the rules: Java 21, Maven, Spring Boot 3, Spring AI, PostgreSQL with PGVector. Model names, temperature, chunk size, overlap, top-k and the similarity threshold live in `application.yml`. API keys come from environment variables only and are never committed or logged. Document and chunk content is never logged. Python is used for `ragas_eval.py` only. The ticket assumes local, single-user use with non-confidential sample documents, and excludes Claude judge scoring (TKT-8) and re-ranking.

**What this builds on.** RagCapstone's snapshot (`main` at `728ee65`) holds only TKT-1. This design depends only on HTTP and configuration contracts from designs that aren't merged yet:
- **TKT-1** (merged): the `rag-debug` MCP server (`mcp` profile, `McpToolsConfig`), `docker-compose.yml` with its init script, `.mcp.json`, Actuator health, the `GEMINI_API_KEY` and DB variables.
- **TKT-2** (`docs/specs/TKT-2-load-and-chunk-design.md`): `rag.chunking.chunk-size-tokens` (512) and `rag.chunking.overlap-tokens` (50). It owns `ChunkingService`.
- **TKT-3** (`docs/specs/TKT-3-embed-store-ingest-design.md`): `POST /api/ingest` (multipart, one part `file`, `X-API-Key: <RAG_API_KEY>`, response `documentId`, `chunkCount`, `quarantinedChunkCount`, `latencyMs`; the same file name replaces the document; 10 per minute), `rag.mcp.app-base-url` and `run_ingestion_test`'s pattern of calling the running app from the MCP server, `RAG_API_KEY` in `.mcp.json`.
- **TKT-4** (`docs/specs/TKT-4-retrieve-relevant-chunks-design.md`): `rag.retrieval.top-k` (5) and `rag.retrieval.similarity-threshold` (0.75). It owns `RetrievalService` and adds `GEMINI_API_KEY` to `.mcp.json`.
- **TKT-5** (`docs/specs/TKT-5-answer-with-citations-design.md`, still in planning): `POST /api/query` with `includeAllChunks`, its `answer` / `sources` / `retrievedChunks` response, the exact refusal sentence, and 30 queries per minute. It owns `ContextBuilderService` and `GenerationService`.

If any of these contracts differ once merged, this design needs `/spec TKT-7 --revise`. `/develop` for TKT-7 can only start once TKT-1 to TKT-5 are merged. The base check in `/plan` brings this ticket onto that `main`.

## Repos

| Order | Repo | What changes |
|---|---|---|
| 1 | RagCapstone | New evaluation: the dataset and the fictional corpus with text copies under `src/test/resources/eval/`, `eval/ragas_eval.py` with `eval-config.yml` and hash-locked requirements, the GitHub Actions workflow `rag-eval.yml` (the repo's first), the recorded baseline under `eval/baseline/`, the `run_rag_evals` MCP tool, Java tests, `.gitignore` and README. Carries this design and the plan. |

SampleRepoAIDLC_FE is untouched. It is an unrelated Angular habit-tracker app, and the ticket asks for one backend repository.

## Decisions made during design

| # | Decision | Chosen | Why |
|---|---|---|---|
| 1 | Repos touched | RagCapstone only | Human accepted the scope check. |
| 2 | Stack | No stack file: RagCapstone already has code, so H-14 doesn't apply | Existing repo. |
| 3 | Unmerged prerequisites | Build on the HTTP and config contracts of TKT-3, TKT-4 and TKT-5's designs | Same approach TKT-5 took for TKT-4. A differing contract means `/spec TKT-7 --revise`. |
| 4 | How a run is set up | **Approach A**: `ragas_eval.py` measures an already running system. It ingests the corpus, asks the questions and scores. CI sets up a fresh stack. | Human's choice over a self-contained runner (B) and a Maven/Testcontainers profile (C). Smallest option, and it matches AC2. |
| 5 | When the defaults miss the AC3 targets | Record and report only. Targets are reported as met or not and never gate. Defaults stay unchanged. | Human's choice. Tuning is follow-up work. |
| 6 | The 3 unanswerable questions | Left out of the RAGAS averages. Each must return exactly the refusal sentence, and any real answer fails the gate (CI included). | Human's choice. |
| 7 | Context precision | RAGAS LLM-judged context precision against `ground_truth`. `ground_truth_context` is reviewer evidence and is checked verbatim against the corpus. | Human's choice. Not affected by chunk boundaries moving when overlap changes. |
| 8 | Corpus | 6 fictional documents across PDF, DOCX, PPTX and HTML, written by `/develop`, each with a plain-text copy for review | Human's choice. |
| 9 | Baseline | Recorded by a developer locally, following a README procedure: 4 runs (k5/o50, k3/o50, k7/o50, k5/o10), committed to `eval/baseline/` | Human's choice over a CI on-demand matrix. |
| 10 | Max judge input (PI-17, `[design decision]`) | 8,000 tokens per item (question + answer + contexts + ground truth, cl100k). An item above it isn't sent and counts as a scoring failure. At most 100 items per run. No session budget, since runs are stateless. | Human's choice; no org starting point. |
| 11 | Trust tiers (PI-02, `[design decision]`) | Dataset: high (committed, reviewed in the PR). Retrieved chunks: medium (internal database, already screened by TKT-2/3/5). App answers: low. No extra screening in Python. Judge output is numbers only, validated to 0..1. | Human's choice: the org starting point applied. |
| 12 | Judge settings | `gemini-2.5-flash` at temperature 0. Embeddings `gemini-embedding-001` for answer relevancy. Kept in `eval/eval-config.yml`, never in code. | Agent's call. The ticket's `application.yml` rule is about the app's settings; the judge isn't the app. Temperature 0 makes scores as stable as the judge allows. |
| 13 | Judge contexts and answer text | Contexts = `retrievedChunks` with a non-null `number` (the chunks that went into the prompt), in score order. `[Sources: …]` markers are removed from the answer before scoring. | Agent's call. Faithfulness is judged against what the generator actually saw. |
| 14 | Output content | Scores, counts, ids and flags only. Never question, answer, chunk or prompt text, on stdout, in files or in CI. Exception messages are reduced to their class name. | Agent's call: the ticket says content is never logged (DATA-33). |
| 15 | Pacing | Queries at 24 per minute (TKT-5 allows 30), ingest at 6 per minute (TKT-3 allows 10). A 429 is retried after `Retry-After`, up to 3 times. | Agent's call. Error-handling conventions' retry limits. |
| 16 | Unscorable items | A metric that isn't a number in [0, 1] (RAGAS gives NaN when the judge's reply can't be parsed) is a scoring failure, left out of that metric's average and listed. More than 10% of items failing means exit 2, never a pass. | Agent's call (PI-20, PI-21). |
| 17 | Ingest problems | Any ingest error, or a corpus document with quarantined chunks, means exit 2 | Agent's call. Scores from a partial corpus would be misleading. |
| 18 | CI triggers | The 4 named services (AC4), plus the eval's own files and a manual run | Human accepted section 2. |
| 19 | Fork PRs and a missing secret | The job fails at its first step with a clear message: fail closed, never a silent pass | DATA-32 (no secrets for fork builds), WEB-74. Human accepted section 2. |
| 20 | Required check | Not made required. The README explains why. | GitHub leaves a path-filtered required check pending on PRs that don't match. |
| 21 | `run_rag_evals` | Runs `ragas_eval.py` as a child process from an argument list, with a cleared environment, piped and capped output, a timeout, one run at a time, and errors returned as data | Human accepted section 3. API-16; follows TKT-3's `run_ingestion_test`. |
| 22 | Testing Python | No pytest files, because Python is allowed for `ragas_eval.py` only. The script carries a network-free `--self-test`, run in CI before the real run. | Ticket constraint. Human accepted section 5. |
| 23 | Python dependencies | `eval/requirements.in` compiled to a hash-locked `eval/requirements.txt`, installed with `--require-hashes` from PyPI. Expected: `ragas` (Apache-2.0), `langchain-google-genai` (MIT), `httpx` (BSD-3-Clause), `tiktoken` (MIT), `PyYAML` (MIT). The plan confirms versions, CVEs and licenses. | OSS-01..12, OSS-16, OSS-21. |
| 24 | RAGAS prompt templates | Reviewed by the plan for the pinned version's three metrics before use. The version is pinned so they can't change silently. | PI-19. |
| 25 | PI-18 static prompt check | Not added. This ticket adds no prompt template; TKT-5's templates are the app's. | Agent's call. A later ticket can add it to this workflow. |
| 26 | File size | `ragas_eval.py` may go over the 300-line soft limit, with small single-purpose functions | The ticket's one-Python-file constraint outranks the soft limit. |

## Architecture

```
Developer shell / CI job / run_rag_evals (child process)
        │  RAG_API_KEY, GEMINI_API_KEY (environment only)
        ▼
eval/ragas_eval.py ──reads── eval/eval-config.yml
        │                    src/test/resources/eval/eval-dataset.json
        │                    src/test/resources/eval/documents/*
        ├─ 1. validate dataset and config            (exit 2 on failure)
        ├─ 2. POST /api/ingest per corpus document    ──> running RagCapstone (loopback)
        ├─ 3. POST /api/query per question            ──> running RagCapstone
        │       includeAllChunks: true, paced 24/min
        ├─ 4. RAGAS evaluate (answerable items)       ──> Gemini judge (gemini-2.5-flash, temp 0)
        │       context precision · faithfulness ·        + gemini-embedding-001
        │       answer relevancy
        ├─ 5. refusal check (unanswerable items)       exact sentence
        └─ 6. JSON report (stdout, --out) + exit 0 / 1 / 2

CI: .github/workflows/rag-eval.yml
    secret check → build jar → docker compose (fresh volume) → java -jar → health UP
    → pip install --require-hashes → ragas_eval.py --self-test → ragas_eval.py → artifact + summary → cleanup

Claude Code ──stdio──> rag-debug MCP server (mcp profile)
                          └─ run_rag_evals ──ProcessBuilder──> eval/.venv python eval/ragas_eval.py
```

Nothing is added to the application's request path. There are no new tables, migrations or endpoints.

## Components

### RagCapstone

**Evaluation data**
- **`src/test/resources/eval/documents/`**: 6 fictional documents about one made-up company:
  - `handbook.pdf`: multi-page, so answers can cite pages;
  - `warranty-guide.pdf`;
  - `product-faq.docx`;
  - `onboarding-deck.pptx`;
  - `returns-policy.html`;
  - `shipping-info.html`.

  Neutral text with no personal data, no secret-like strings, `example.com` addresses only, and nothing instruction-like, so TKT-2/3 screening doesn't quarantine it. The plan picks how the binaries are produced: not with Python, and with no new runtime dependency.
- **`src/test/resources/eval/documents-text/<name>.md`**: the plain text of each document, for review in the PR and for the verbatim check. It is never ingested.
- **`src/test/resources/eval/eval-dataset.json`**: `{ "version": 1, "items": [ … ] }`. Item:
  ```json
  { "id": "q01", "question": "How many days do customers have to return an item?",
    "ground_truth": "Customers can return an item within 30 days of delivery.",
    "ground_truth_context": ["Items may be returned within 30 days of delivery …"],
    "kind": "direct", "documents": ["returns-policy.html"], "reviewed": true }
  ```
  - `kind` is one of `direct`, `multi_chunk` or `unanswerable`.
  - At least 20 answerable items: at least 8 `direct`, at least 6 `multi_chunk` (spanning 2+ chunks or 2 documents), and at least 3 per document type (PDF, DOCX, PPTX, HTML).
  - At least 3 `unanswerable` items: plausible questions the corpus doesn't cover, with `ground_truth` set to the refusal sentence and `ground_truth_context: []` and `documents: []`.
  - Ids are unique. Every item has `reviewed: true`.
  - No question trips TKT-5's screening (no instruction-like text, no PII, no secret-like strings) or exceeds 256 tokens.

**Evaluation script**
- **`eval/ragas_eval.py`**: the only Python file. CLI:
  ```
  python eval/ragas_eval.py [--base-url http://127.0.0.1:8080] [--skip-ingest] [--label k5-o50] [--out FILE] [--self-test]
  ```
  1. Load and validate `eval-config.yml` and the dataset (structure and counts as above, at most `max-items`, every named document present). Read `RAG_API_KEY` and `GEMINI_API_KEY` from the environment; a missing one exits 2 naming the variable, never a value. `--base-url` must be loopback (`127.0.0.1`, `::1`, `localhost`); CI runs the app on the runner, so this holds there too.
  2. Unless `--skip-ingest`: upload each file in `documents/` to `POST /api/ingest`, part `file`, `X-API-Key`. Any non-2xx response, or `quarantinedChunkCount > 0`, means exit 2 with the file name and the app's error code.
  3. For each item: `POST /api/query` with `{"question": …, "includeAllChunks": true}`, paced at `queries-per-minute`. A 429 waits `Retry-After` (up to 3 retries). Any other error is recorded on the item, and the run continues. Keep `answer`, the latency, `sources` count, and the chunks with a non-null `number`, in score order.
  4. Answerable items: strip `[Sources: …]` markers from the answer. Count the judge input (cl100k); above `max-input-tokens` → scoring failure. Otherwise send to RAGAS `evaluate` with `LLMContextPrecisionWithReference`, `Faithfulness` and `ResponseRelevancy`. The judge is `ChatGoogleGenerativeAI` (`judge.model`, `judge.temperature`) and the embeddings are `GoogleGenerativeAIEmbeddings` (`judge.embedding-model`), through RAGAS's LangChain wrappers. `RunConfig` uses `max-workers`, `timeout-seconds` and `max-retries` (exponential backoff). Each metric value must be a finite number in [0, 1]; anything else is a scoring failure for that metric.
  5. Unanswerable items: `refused` is true when the answer, trimmed, equals `refusal-sentence` exactly.
  6. Aggregate: the mean of each metric over its valid values; targets met or not; gate passed when context precision ≥ `gate.context-precision`, faithfulness ≥ `gate.faithfulness` and every unanswerable item is refused. Print the report (see Interfaces) to stdout and to `--out`.
  7. Exit 0 if the gate passes. Exit 1 if it fails. Exit 2 on an error: invalid input, app unreachable, ingest failure, or more than `max-scoring-failure-ratio` of answerable items unscorable for any metric.

  Logging: RAGAS, LangChain and httpx loggers are set to WARNING. Errors print the exception class and the item id only, never messages that could carry text. `--self-test` runs built-in fake app responses and fake judge scores, with no network, and checks:
  - marker stripping and the context choice;
  - the refusal check and the token cap;
  - NaN and out-of-range scores becoming scoring failures, and the failure ratio;
  - averages, targets, the gate and exit codes.

  It exits 0 or 1.
- **`eval/eval-config.yml`**:
  ```yaml
  judge:
    model: gemini-2.5-flash
    temperature: 0.0
    embedding-model: gemini-embedding-001
    max-input-tokens: 8000
    max-workers: 4
    timeout-seconds: 120
    max-retries: 3
  gate:
    context-precision: 0.70
    faithfulness: 0.80
  targets:
    context-precision: 0.75
    faithfulness: 0.85
  run:
    queries-per-minute: 24
    ingests-per-minute: 6
    request-timeout-seconds: 90
    max-items: 100
    max-scoring-failure-ratio: 0.10
  refusal-sentence: "I don't have enough information to answer this."
  ```
- **`eval/requirements.in`** and **`eval/requirements.txt`**: the direct dependencies (decision 23), compiled with hashes (pip-tools). Python 3.12.
- **`eval/baseline/`**: `k5-o50.json`, `k3-o50.json`, `k7-o50.json`, `k5-o10.json` (the script's reports) and `README.md`. That README has a comparison table: each metric per variant, the difference from `k5-o50`, targets met, refusals, the commit, the date and the judge model. It also has two or three plain sentences on what the comparison shows. Recorded once by a developer following the main README's procedure.

**CI**
- **`.github/workflows/rag-eval.yml`**:
  - Triggers:
    - `pull_request` (opened, synchronize, reopened) with `paths`: `**/ChunkingService.java`, `**/RetrievalService.java`, `**/ContextBuilderService.java`, `**/GenerationService.java`, `eval/**`, `src/test/resources/eval/**`, `.github/workflows/rag-eval.yml`;
    - `workflow_dispatch`.
  - `permissions: contents: read`. `concurrency: rag-eval-${{ github.event.pull_request.number || github.ref }}` with cancel-in-progress. One job on `ubuntu-latest`, `timeout-minutes: 30`. Every action pinned by full commit SHA.
  - Steps:
    1. Fail if `secrets.GEMINI_API_KEY` is empty, with the message "The RAG evaluation needs the GEMINI_API_KEY repository secret. Pull requests from forks don't receive secrets; a maintainer must run this workflow manually."
    2. Checkout. Set up Temurin 21 with the Maven cache. Run `./mvnw -B -DskipTests package`.
    3. Generate `POSTGRES_PASSWORD`, `RAG_APP_PASSWORD`, `RAG_READONLY_PASSWORD` and `RAG_API_KEY` with `openssl rand -hex 32`, each masked (`::add-mask::`). Export the DB variables to match.
    4. `docker compose up -d --wait` (fresh runner, so a fresh volume).
    5. Start `java -jar target/ragcapstone.jar` in the background with the DB variables, `GEMINI_API_KEY` and `RAG_API_KEY`, logging to a file. Poll `/actuator/health` until `UP`, giving up after 120 s.
    6. Set up Python 3.12. Run `pip install --require-hashes -r eval/requirements.txt`.
    7. `python eval/ragas_eval.py --self-test`, then `python eval/ragas_eval.py --label ci --out eval-result.json`.
    8. Write the metrics, gate and refusals as a table to `$GITHUB_STEP_SUMMARY`. Upload `eval-result.json` as an artifact (`retention-days: 30`). On failure, upload the app log (no content, per TKT-5; `retention-days: 7`).
    9. `if: always()`: stop the app and run `docker compose down -v`.
  - The job fails on exit code 1 or 2.

**MCP tool**
- **`mcp/RagEvalTool`**: `@Tool(name = "run_rag_evals")`, `@Profile("mcp")`, registered in `McpToolsConfig` with the other tools. Input `{ "skipIngest": false }` (optional boolean).
  - It builds the command as an argument list: the absolute Python executable, the absolute script path, `--base-url <rag.mcp.app-base-url>`, `--out <temp file>`, plus `--skip-ingest` when asked. No shell.
  - It clears the child's environment and copies in only `PATH` (and `SYSTEMROOT` on Windows), `GEMINI_API_KEY` and `RAG_API_KEY`.
  - It reads stdout through a pipe, capped at `max-output-bytes`, and discards stderr. Nothing reaches the MCP stdio channel.
  - It waits up to `rag.mcp.eval.timeout` and kills the child on timeout. A second call while one runs is refused (a single lock). It deletes the temp file afterwards.
  - It returns the parsed report plus `exitCode` and `error`, and catches every failure at the tool boundary.
- **`config/McpEvalProperties`** (or an extension of TKT-3's `McpProperties`; the plan picks): `rag.mcp.eval`:
  - `python-executable`: default `eval/.venv/bin/python`, or `eval\.venv\Scripts\python.exe` on Windows, resolved against the working directory;
  - `script`: default `eval/ragas_eval.py`;
  - `timeout`: `Duration`, default 15m;
  - `max-output-bytes`: default 1048576.

  Active in the `mcp` profile. `rag.mcp.app-base-url` (TKT-3, loopback-checked) is reused.
- **`.mcp.json`**: `env` passes `GEMINI_API_KEY` and `RAG_API_KEY` as `${VAR}` references. They're added here if TKT-3/TKT-4 haven't already.

**Repo files**
- **`.gitignore`**: add `eval/.venv/`, `eval/out/` and `eval-result.json`.
- **`README.md`**: a new "Evaluating quality (RAGAS)" section covering:
  - setting up `eval/.venv` from `requirements.txt` (with `--require-hashes`);
  - running against the local app, what the metrics, targets and gate mean, and the exit codes;
  - `run_rag_evals`;
  - the CI workflow, the `GEMINI_API_KEY` repository secret, fork PRs, and why it isn't a required check;
  - the baseline procedure: start from an empty database (`docker compose down -v` then `up -d`); run 4 times with the app restarted on `RAG_RETRIEVAL_TOPK=3|7` or `RAG_CHUNKING_OVERLAPTOKENS=10` (each run re-ingests, and same names replace); save each report to `eval/baseline/<label>.json`; update `eval/baseline/README.md`;
  - that numbers from a database holding other documents aren't comparable.

## Interfaces

RagCapstone is the only touched repo, so there's no interface between repos. What this ticket uses and provides:

**Uses, from other tickets' designs (unchanged):**
- `POST /api/ingest` (TKT-3): multipart part `file`, header `X-API-Key`. `data.chunkCount` and `data.quarantinedChunkCount` are read. 10 per minute.
- `POST /api/query` (TKT-5): body `{"question": string, "includeAllChunks": true}`, header `X-API-Key`. The response fields read are:
  - `data.answer`;
  - `data.sources[]`, for the count;
  - `data.latencyMs`;
  - `data.retrievedChunks[]`, with `number` (null when dropped before the prompt), `text` and `score`, in score order.

  The refusal sentence is exactly `I don't have enough information to answer this.` 30 per minute. Errors use the org envelope.
- Config keys bound through Spring's relaxed binding for the baseline: `rag.retrieval.top-k` (TKT-4, `RAG_RETRIEVAL_TOPK`) and `rag.chunking.overlap-tokens` (TKT-2, `RAG_CHUNKING_OVERLAPTOKENS`).
- `rag.mcp.app-base-url` and the `rag-debug` server (TKT-1/TKT-3).

**Provides: `ragas_eval.py` report (stdout and `--out`), also returned by `run_rag_evals`:**
```json
{
  "label": "k5-o50",
  "startedAt": "2026-12-28T12:00:00Z",
  "durationSeconds": 312,
  "judge": { "model": "gemini-2.5-flash", "temperature": 0.0, "embeddingModel": "gemini-embedding-001", "ragasVersion": "x.y.z" },
  "dataset": { "version": 1, "answerable": 20, "unanswerable": 3 },
  "metrics": { "contextPrecision": 0.81, "faithfulness": 0.88, "answerRelevancy": 0.84 },
  "targets": {
    "contextPrecision": { "target": 0.75, "met": true },
    "faithfulness": { "target": 0.85, "met": true }
  },
  "gate": {
    "passed": true,
    "thresholds": { "contextPrecision": 0.70, "faithfulness": 0.80 },
    "unanswerableRefused": 3, "unanswerableTotal": 3,
    "failures": []
  },
  "scoringFailures": [ { "id": "q07", "metric": "faithfulness", "reason": "NOT_A_NUMBER" } ],
  "items": [
    { "id": "q01", "kind": "direct", "documentTypes": ["html"],
      "contextPrecision": 0.92, "faithfulness": 1.0, "answerRelevancy": 0.88,
      "refused": false, "retrievedCount": 5, "promptChunkCount": 5, "citedCount": 1,
      "latencyMs": 2140, "error": null }
  ]
}
```
- `gate.failures` lists plain reasons, e.g. `"faithfulness 0.76 < 0.80"` or `"q22 (unanswerable) was answered"`.
- `scoringFailures[].reason` is one of `NOT_A_NUMBER`, `OUT_OF_RANGE`, `INPUT_TOO_LARGE`, `JUDGE_ERROR` or `QUERY_FAILED`.
- `items[].error` is the app's error code or an exception class name, never a message.
- Metric values are rounded to 4 decimals. No field ever holds question, answer, chunk or prompt text.
- On exit 2 before scoring, the report is `{ "label", "startedAt", "error": "<short reason>", "exitCode": 2 }`.

**Provides: MCP `run_rag_evals` (stdio, server `rag-debug`).** Input:
```json
{ "skipIngest": false }
```
Output: `{ "exitCode": 0, "report": { …the report above… }, "error": null }`.
- Possible `error` values:
  - `"Python environment not found at <path>; see README"`;
  - `"GEMINI_API_KEY is not set"`, `"RAG_API_KEY is not set"`;
  - `"app not reachable at 127.0.0.1:8080"` (from the script's report);
  - `"evaluation timed out after 15m"`, `"output exceeded 1 MB"`;
  - `"an evaluation is already running"`.
- `report` is null when it couldn't be parsed.
- The tool call itself never fails and never includes a key.

**Provides: the CI check `rag-eval`.** It fails when the script exits 1 or 2, or when the secret is missing.

**Environment variables:** no new ones. `GEMINI_API_KEY` and `RAG_API_KEY` are read by the script and passed by the MCP tool. CI needs a `GEMINI_API_KEY` repository secret and generates everything else per run.

## Data flow

1. **Start.** The script loads the config and dataset and checks them, plus the keys and the base URL. Anything wrong → exit 2.
2. **Ingest** (unless skipped). Each corpus document is uploaded to the app at 6 per minute. The app parses, screens, chunks, embeds (Gemini via Spring AI) and stores it, replacing any earlier version with the same name.
3. **Ask.** Each question goes to `POST /api/query` at 24 per minute, with `includeAllChunks: true`. The app retrieves, builds its prompt, generates with Gemini, validates and returns. The script keeps the answer, the prompt chunks and the counts in memory.
4. **Score.** Answerable items go to RAGAS. The judge (Gemini, temperature 0) rates context precision against `ground_truth`, faithfulness against the prompt chunks, and answer relevancy (with Gemini embeddings). Scores are validated to [0, 1]. Unanswerable items are checked for the exact refusal.
5. **Report.** Averages, targets and the gate are computed, and the JSON report is written. The exit code reflects the gate.
6. **CI** wraps steps 1–5 in a fresh stack and publishes only the report. **`run_rag_evals`** wraps them in a child process and returns the report to Claude Code.

**Sensitive data (DATA-02).** This ticket introduces no new personal or regulated data. The corpus and dataset are fictional and reviewed.

| Where | What it holds |
|---|---|
| Repo | Fictional documents, their text copies, questions and expected answers, baseline reports (scores only) |
| App (TKT-3/5) | Corpus chunks in PGVector, as for any ingested document |
| Gemini via the app (Spring AI) | As TKT-3/TKT-5 describe |
| Gemini judge (a third party, called by RAGAS from the script) | Question, answer, prompt chunk text and ground truth for each answerable item: fictional text only |
| Script memory | Answers and chunk text during the run, never written out |
| stdout, `--out`, CI summary and artifact, MCP output | Scores, counts, ids, flags, error codes |
| CI logs | No keys (masked), no content |

Nothing sensitive is stored, so no retention period (DATA-03) applies beyond the artifacts' 30 and 7 days.

## Error handling

- **Script, invalid input** (config, dataset, keys, base URL): exit 2 before any call, with a short reason in the report.
- **App unreachable or ingest failure**: exit 2 with the reason (file name and the app's error code). Never a partial score.
- **Query errors**: a 429 waits `Retry-After`, up to 3 retries (logged at WARN with the item id). Any other error is recorded on the item as `QUERY_FAILED` with the app's code. An answerable item that failed counts as a scoring failure. An unanswerable item that failed counts as not refused, so the gate fails.
- **Judge errors**: RAGAS retries transient failures (`max-retries`, exponential backoff, `timeout-seconds`). A remaining failure or an invalid value is a scoring failure. Above 10% → exit 2.
- **Never printed**: keys, question, answer, chunk or prompt text, or exception messages. Only class names, ids and codes.
- **CI**: every failing step fails the job. Cleanup always runs. A missing secret fails first, with the fork explanation.
- **`run_rag_evals`**: every failure is returned as `error` and logged to `logs/mcp.log` at WARN (exit code, reason, no output text, no keys). The child is killed on timeout. The lock is always released (`finally`).

## Testing

### RagCapstone

No test calls Gemini or any external service. `./mvnw verify` and `./mvnw spotless:check` must pass. No Python test files (decision 22).

- **AC1: dataset and corpus** (`eval/EvalDatasetTest`, JUnit, reads the files):
  - the counts: ≥ 20 answerable, ≥ 8 `direct`, ≥ 6 `multi_chunk`, ≥ 3 per document type, ≥ 3 `unanswerable`;
  - every item has the required fields, `reviewed: true` and a unique id;
  - every named document exists in `documents/` and has a text copy;
  - every `ground_truth_context` passage appears verbatim in that document's text copy;
  - unanswerable items have the refusal sentence and empty lists;
  - no question exceeds 256 tokens;
  - no file in the corpus, text copies or dataset matches TKT-2's PII and secret patterns or its injection signature library.
- **AC2 and the gate logic**: `ragas_eval.py --self-test` (run in CI before the real run) covers:
  - marker stripping, and contexts taken only from chunks with a `number`;
  - the exact refusal match, including a near-miss that doesn't count;
  - the 8,000-token cap;
  - NaN and out-of-range scores, and the failure ratio leading to exit 2;
  - averages, targets met or missed without affecting the gate;
  - gate pass, a faithfulness fail, a context-precision fail, and an answered unanswerable item failing;
  - exit codes 0, 1 and 2;
  - no text fields in the report.
- **AC3 and AC5**: covered by the recorded baseline (`eval/baseline/`, by hand). A Java test checks that the four baseline files exist and parse, carry the four labels, and that `eval/baseline/README.md` lists them.
- **AC4: workflow file** (`eval/RagEvalWorkflowTest`, parses the YAML):
  - the `pull_request` paths include the four service files;
  - `permissions` is `contents: read` only;
  - every `uses:` is pinned to a 40-character SHA;
  - the secret check is the first step;
  - the self-test runs before the real run;
  - cleanup has `if: always()`;
  - no secret is echoed.
- **AC6: `run_rag_evals`** (`mcp/RagEvalToolTest`, with a stub executable script written to a temp folder in place of Python):
  - the parsed report and exit code are returned;
  - a missing interpreter gives the "Python environment not found" error;
  - each missing key gives an error naming it;
  - the child's environment holds only the allowed variables;
  - `--skip-ingest` is passed when asked;
  - a hanging stub is killed at a short configured timeout;
  - output over the cap is refused;
  - a second concurrent call gets "already running";
  - unparsable output gives `report: null` with an error;
  - nothing reaches the MCP stdout.

  `McpServerIT` (TKT-1) also asserts that the server lists `run_rag_evals` next to the existing tools. `McpConfigFileTest` asserts that `.mcp.json` passes `GEMINI_API_KEY` and `RAG_API_KEY` as `${VAR}`.
- **Live, by hand (not CI)**: one full `ragas_eval.py` run against the local stack, the baseline procedure, and one `run_rag_evals` call from Claude Code.

## Out of scope

- Claude judge scoring (TKT-8) and re-ranking (ticket).
- Changing defaults or prompts to reach the AC3 targets (decision 5).
- A CI-produced baseline, and making `rag-eval` a required check.
- The final 10-document / 20-question check and the full-stack compose (TKT-10).
- Access-control negative queries (RAG-25). This ticket adds no retrieval path and the store has one tenant. Later retrieval changes add their queries to this dataset.
- A PI-18 static check on the app's prompt templates.
- Running the evaluation on every PR, or on a schedule.
- Any change to SampleRepoAIDLC_FE.
