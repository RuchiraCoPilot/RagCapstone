# TKT-7 Measure Quality with RAGAS Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add a repeatable RAGAS evaluation of RagCapstone (context precision, faithfulness, answer relevancy, Gemini as judge): a reviewed dataset and fictional corpus, `eval/ragas_eval.py`, a CI quality gate, a recorded k and overlap baseline, and a `run_rag_evals` Claude Code tool.

**Architecture:** `eval/ragas_eval.py` measures an already running app on loopback: it ingests the corpus through `POST /api/ingest`, asks each question through `POST /api/query` (`includeAllChunks: true`), scores answerable items with RAGAS and checks unanswerable items for the exact refusal sentence. Output is scores, counts and ids only; exit 0 (gate passed), 1 (gate failed), 2 (error). `.github/workflows/rag-eval.yml` builds a fresh stack and runs it; the `rag-debug` MCP server's `run_rag_evals` tool runs it as a child process. Nothing is added to the app's request path: no tables, migrations or endpoints.

**Tech Stack:** Java 21, Maven wrapper, Spring Boot 3.5.x, Spring AI 1.1.x, JUnit 5, AssertJ, Spotless (google-java-format); Python 3.12 for `eval/ragas_eval.py` only (`ragas`, `langchain-google-genai`, `httpx`, `tiktoken`, `PyYAML`); GitHub Actions.

**Spec:** `docs/specs/TKT-7-measure-quality-ragas-design.md` (approved at commit `a4e1b8aaa9ac0fc1ad906c50e38250d3b912ea66`). Ticket: `tickets/TKT-7.md`.

## Repo map

| Order | Repo | Tasks | What changes |
|---|---|---|---|
| 1 | RagCapstone | 1–10 | fictional corpus and its builder (1), reviewed dataset (2), `ragas_eval.py` with config, hash-locked deps and self-test (3–6), `run_rag_evals` MCP tool (7), `rag-eval.yml` quality gate (8), recorded baseline (9), README (10) |

## Global Constraints

Every task's requirements include these. Values are copied from the ticket, the design and the ADR.

- Java 21, Maven through the wrapper (`./mvnw`; `.\mvnw.cmd` on Windows), Spring Boot 3.5.x, Spring AI 1.1.x as set by TKT-1. `./mvnw verify` and `./mvnw spotless:check` must pass before a PR. No test calls Gemini or any external service. Tests that start no database and need no Docker are unit tests; `McpServerIT` is the only one that needs a container runtime.
- The ticket's rules: model names, temperature, chunk size, overlap, top-k and similarity threshold live in `application.yml`, never in Java code. API keys come from environment variables only and are never committed or logged. Document and chunk content is never logged. Python is used for `eval/ragas_eval.py` only: no other `.py` file, no pytest files, no Python in the Java build.
- Judge: `gemini-2.5-flash` at temperature `0.0`; embeddings `gemini-embedding-001`; settings in `eval/eval-config.yml`, never in code.
- Gate: context precision `>= 0.70`, faithfulness `>= 0.80`, and every unanswerable item refused. Targets (reported only, never gating): context precision `0.75`, faithfulness `0.85`. Defaults of the app are not tuned to reach them.
- Refusal sentence, exactly: `I don't have enough information to answer this.` (straight ASCII apostrophe, a trimmed answer must equal it).
- Pacing: queries 24 per minute, ingests 6 per minute; a 429 waits `Retry-After`, at most 3 retries. A metric value that is not a finite number in [0, 1] is a scoring failure; more than 10% of answerable items failing for any metric means exit 2. Judge input cap 8,000 cl100k tokens per item, at most 100 items per run.
- Output (stdout, `--out`, CI summary and artifact, MCP result, logs) holds scores, counts, ids, flags and error codes only. Never a question, answer, chunk or prompt text, a key, or an exception message (class names only).
- `--base-url` must be loopback (`127.0.0.1`, `::1`, `localhost`).
- Trust tiers (PI-02): dataset high, retrieved chunks medium, app answers low; no extra screening in Python; judge output validated to [0, 1]. PI-17 cap above.
- CI: `permissions: contents: read`, every `uses:` pinned to a 40-character commit SHA, the workflow is not a required check, fork pull requests fail at the first step (fail closed).
- Corpus and dataset: fictional, no personal data, no secret-like strings, nothing instruction-like. They must pass TKT-2's `SensitiveDataRedactor` and `InjectionScanner` with no hit. The redactor matches every email address, `example.com` ones included, so the corpus contains no email addresses at all.
- Code style (architecture conventions, `SPRING-*`): constructor injection, `@Validated` `@ConfigurationProperties` records, one concept per file, functions about 30 lines or less and at most 3 parameters (Python helpers included; pass a small dataclass when more are needed), no dead code, no empty catch blocks. `ragas_eval.py` may pass 300 lines (decision 26) but stays made of small single-purpose functions.
- Out of scope (do not add): Claude judge scoring, re-ranking, tuning defaults or prompts, a CI-produced baseline, a required check, a PI-18 check, evaluation on every PR or on a schedule, RAG-25 negative queries, any change to SampleRepoAIDLC_FE, any application endpoint, table or migration.

Prerequisite: this branch contains `main` at `253c548` (TKT-1 and TKT-2 merged; base merge made in the `/plan` round of 2026-12-29). TKT-3, TKT-4 and TKT-5 are not merged yet; this plan is written against their approved designs. Task 1 step 1 checks they are merged and stops if not.

## Review Focus

Inputs the design implies that no acceptance criterion names directly. Each has a test in the task that owns the code.

1. An answerable item whose query returned no prompt chunks (retrieval empty or retrieval off): it is not sent to the judge, and scores 0.0 for all three metrics, so a retrieval regression lowers the averages and trips the gate instead of vanishing as "unscorable". Test: Task 5, `no_prompt_chunks_scores_zero`.
2. A `200` answer whose body is not the expected JSON (missing `data.answer`, a string where a list belongs): the item is `QUERY_FAILED` with code `BAD_RESPONSE`, never a crash, and an unanswerable item counts as not refused. Test: Task 4, `bad_response_body_is_query_failed`.
3. A base URL that looks loopback but is not (`http://127.0.0.1@example.org`, `http://example.org@127.0.0.1`, `file:///etc/passwd`, `http://localhost.example.org`): rejected with exit 2. Test: Task 3, `base_url_loopback_only`.
4. A 429 with a missing, non-numeric, zero or huge `Retry-After`: the wait is 5 s when unusable and never more than 60 s, still at most 3 retries. Test: Task 4, `retry_after_is_bounded`.
5. A child process that writes megabytes to stderr, or a script path containing a space: the tool never hangs on a full pipe and still finds the script. Test: Task 7, `stderrFloodDoesNotHang` and `scriptPathWithSpaceWorks`.

## Dependency check (for the PR description's "New dependencies" section)

Checked on PyPI and OSV on 2026-12-29. Every package is a stable release published within the last 12 months, has a source repository, and has no OSV advisory at the pinned version. No Java dependency is added: tests use SnakeYAML, Jackson, jtokkit, PDFBox and POI, already declared in `pom.xml`.

| Repo | Package | Version | License | Registry |
|---|---|---|---|---|
| RagCapstone | `ragas` | 0.4.4 | Apache-2.0 | https://pypi.org/project/ragas/ |
| RagCapstone | `langchain-google-genai` | 4.6.1 | MIT | https://pypi.org/project/langchain-google-genai/ |
| RagCapstone | `httpx` | 0.29.0 | BSD-3-Clause | https://pypi.org/project/httpx/ |
| RagCapstone | `tiktoken` | 0.14.0 | MIT | https://pypi.org/project/tiktoken/ |
| RagCapstone | `PyYAML` | 6.0.5 | MIT | https://pypi.org/project/PyYAML/ |

- `pip-tools` 7.7.0 (BSD-3-Clause) compiles the lock file. It is a local developer tool, not in a manifest (out of scope of the OSS rules), and the README names the version.
- `ragas` 0.4.4: its repository moved from `explodinggradients/ragas` to `vibrantlabsai/ragas` (GitHub answers `301`); the package has existed since 2023 with 90 releases, so it is the intended package. Importing metrics from `ragas.metrics` is deprecated there (removal in v1.0) and still works with `evaluate`; the version is pinned and hash-locked, and Task 5 silences that one warning at the import.
- If `pip-compile` cannot resolve `langchain-google-genai` 4.6.1 together with `ragas` 0.4.4, lower `langchain-google-genai` to the newest release that resolves, update this table's row and `THIRD_PARTY_NOTICES.md`, and say so in the PR.

---

## Repo 1: RagCapstone

### Task 1 [RagCapstone]: Fictional corpus and its builder

**Files:**
- Create: `src/test/resources/eval/documents-text/{handbook,warranty-guide,product-faq,onboarding-deck,returns-policy,shipping-info}.md`
- Create (generated, committed): `src/test/resources/eval/documents/{handbook.pdf,warranty-guide.pdf,product-faq.docx,onboarding-deck.pptx,returns-policy.html,shipping-info.html}`
- Create: `src/test/java/com/ragcapstone/eval/EvalCorpusBuilder.java`, `src/test/java/com/ragcapstone/eval/EvalFiles.java`
- Test: `src/test/java/com/ragcapstone/eval/EvalCorpusTest.java`
- Modify: `.gitattributes` (add `src/test/resources/eval/documents/* binary`)

**Interfaces:**
- Produces: `EvalFiles` (package-private, test scope):
  - `static final Path ROOT = Path.of("src/test/resources/eval")`
  - `static String textCopy(String documentName)` (the `documents-text/<stem>.md` content for e.g. `returns-policy.html`)
  - `static List<String> documentNames()` (the six file names in `documents/`, sorted)
  - `static JsonNode dataset()` (parsed `eval-dataset.json`, Task 2)
- Produces: `EvalCorpusBuilder.main(String[] args)`: reads every `documents-text/*.md`, writes the binary named by the table below into `documents/`.

- [ ] **Step 1: Prerequisite gate for the whole plan.** `git log --oneline origin/main` must show TKT-3, TKT-4 and TKT-5 merged, and the merged code must match what the design uses: `POST /api/ingest` (multipart part `file`, response `chunkCount`, `quarantinedChunkCount`), `POST /api/query` with `includeAllChunks` and `data.retrievedChunks[].number`, the refusal constant `InsufficientAnswer`, `rag.retrieval.top-k`, and `rag.mcp.app-base-url` in `application.yml`. If any is missing or differs, stop and report `Next: /spec TKT-7 --revise` (design decision 3). Merge `origin/main` into the branch when it moved.

- [ ] **Step 2: Write the six text copies.** One made-up company (pick the name once and use it in all six), neutral business text with no email address, phone number, long digit run, key-like string or instruction-like phrase (TKT-2's redactor and injection library must find nothing; ASCII only, so the PDF font can show it). Format: line 1 `# <title>`; each paragraph is one line, paragraphs separated by one blank line; `## <heading>` lines allowed; a line holding only `<!-- page -->` starts a new PDF page and `<!-- slide -->` a new PPTX slide (ignored by the other formats). Content plan: `handbook` (3 pages: company overview, working hours and leave, expenses), `warranty-guide` (2 pages: what the warranty covers, how to claim), `product-faq` (a DOCX, 8 to 10 questions with answers), `onboarding-deck` (5 slides: welcome, tools, first week, support, security basics), `returns-policy` and `shipping-info` (HTML; returns and shipping both mention the 30-day delivery window so a question can span them). Each of `handbook`, `warranty-guide`, `product-faq` and `onboarding-deck` holds at least 900 cl100k tokens, so questions can span 2 chunks (Task 2).

- [ ] **Step 3: Write the failing test** `EvalCorpusTest`:

```java
@Test void sixDocumentsWithTextCopies()          // documentNames() equals the six names; each has a non-empty textCopy
@Test void textCopiesAreAsciiOnly()              // every char < 128
@Test void binariesHaveTheirFormat()             // new Tika().detect(bytes) equals application/pdf, ...wordprocessingml.document, ...presentationml.presentation, text/html
@Test void corpusHasNoPersonalDataSecretsOrInjection()
    // for each text copy: new SensitiveDataRedactor().redact(text).countsByType() isEmpty
    //                    new InjectionScanner(new InjectionSignatures(), new TokenCounter(), new TextNormalizer()).scan(text) isEmpty
@Test void builderMapsMarkersToPagesAndSlides()  // build handbook in memory: PDF page count 3 (PDFBox Loader); onboarding-deck PPTX slide count 5
```

- [ ] **Step 4: Run** `./mvnw -q test -Dtest=EvalCorpusTest`. Expected: FAIL (classes and files missing).

- [ ] **Step 5: Implement `EvalCorpusBuilder`.** Public static methods `byte[] pdf(String text)`, `byte[] docx(String text)`, `byte[] pptx(String text)`, `byte[] html(String text)` plus `main`. `pdf`: PDFBox, Helvetica 12 pt, one page per `<!-- page -->` section (a section too long for one page continues on a new page), paragraphs wrapped on spaces at 90 characters (`showText` cannot take a line break). `docx`: `XWPFDocument`, one paragraph per text paragraph, headings as bold runs. `pptx`: `XMLSlideShow`, one slide per `<!-- slide -->` section, the `#`/`##` line as a title text box and the other paragraphs as body paragraphs (follow `DocumentFixtures.pptx` for the POI calls). `html`: `<!DOCTYPE html><html><head><meta charset="utf-8"><title>…</title></head><body>` with `<h1>`, `<h2>`, `<p>`, HTML-escaped. No new dependency: PDFBox and POI are already declared. Run `main` once (from the IDE, or after `./mvnw -q test-compile` with `java -cp target/test-classes:target/classes:<the project's dependency classpath> com.ragcapstone.eval.EvalCorpusBuilder`) and commit the six outputs.

- [ ] **Step 6: Run** `./mvnw -q test -Dtest=EvalCorpusTest`. Expected: PASS.

- [ ] **Step 7: Commit** `git add src/test/resources/eval src/test/java/com/ragcapstone/eval .gitattributes` then `git commit -m "test(eval): add fictional evaluation corpus and builder"`.

### Task 2 [RagCapstone]: Reviewed evaluation dataset (AC1)

**Files:**
- Create: `src/test/resources/eval/eval-dataset.json`
- Test: `src/test/java/com/ragcapstone/eval/EvalDatasetTest.java`

**Interfaces:**
- Consumes: `EvalFiles.dataset()`, `EvalFiles.textCopy(String)`, `EvalFiles.documentNames()` (Task 1).
- Produces: the dataset file Task 3's loader validates: `{ "version": 1, "items": [ { "id", "question", "ground_truth", "ground_truth_context": [..], "kind": "direct"|"multi_chunk"|"unanswerable", "documents": [..], "reviewed": true } ] }`.

- [ ] **Step 1: Write the failing test** `EvalDatasetTest` (every constant it uses is a named `private static final`):

```java
@Test void hasAtLeast20AnswerableAnd3Unanswerable()   // kind != unanswerable >= 20; unanswerable >= 3
@Test void kindsAndDocumentTypesAreCovered()          // direct >= 8, multi_chunk >= 6; for each of pdf, docx, pptx, html >= 3 items whose documents include that type
@Test void everyItemIsCompleteAndReviewed()           // id unique, question/ground_truth non-blank, reviewed == true, kind valid, ground_truth_context present
@Test void namedDocumentsExistWithTextCopies()        // each name in documentNames()
@Test void groundTruthContextIsVerbatimInTheTextCopy()// each passage is contained in textCopy(name) of one of the item's documents
@Test void multiChunkItemsSpanTwoChunks()             // documents.size() >= 2, or (>= 2 passages and the cl100k token distance between the starts of the first two passages in the document's text copy is > 512; use TokenCounter.count on the text before the passage)
@Test void unanswerableItemsCarryTheRefusal()         // ground_truth equals the refusal sentence, ground_truth_context [] and documents []
@Test void questionsAreShortAndClean()                // <= 256 tokens; no hit from SensitiveDataRedactor or InjectionScanner on question or ground_truth
@Test void datasetHasNoTextOutsideTheSchema()         // only the seven field names
```

- [ ] **Step 2: Run** `./mvnw -q test -Dtest=EvalDatasetTest`. Expected: FAIL (file missing).

- [ ] **Step 3: Write `eval-dataset.json`**: 23 items, `version` 1, every item `reviewed: true`, ground truths written from the text copies, passages copied from them (one line each, no newline). Required spread:

| Ids | kind | Documents |
|---|---|---|
| q01–q03 | direct | `handbook.pdf` |
| q04 | multi_chunk (2 passages > 512 tokens apart) | `handbook.pdf` |
| q05 | direct | `warranty-guide.pdf` |
| q06 | multi_chunk | `warranty-guide.pdf` |
| q07–q09 | direct | `product-faq.docx` |
| q10 | multi_chunk | `product-faq.docx` |
| q11–q13 | direct | `onboarding-deck.pptx` |
| q14 | multi_chunk | `onboarding-deck.pptx` |
| q15–q16 | direct | `returns-policy.html` |
| q17–q18 | direct | `shipping-info.html` |
| q19 | multi_chunk (two documents) | `returns-policy.html`, `shipping-info.html` |
| q20 | multi_chunk (two documents) | `product-faq.docx`, `warranty-guide.pdf` |
| q21–q23 | unanswerable | none: plausible questions the corpus never covers |

- [ ] **Step 4: Run** `./mvnw -q test -Dtest=EvalDatasetTest`. Expected: PASS. If `multiChunkItemsSpanTwoChunks` fails, lengthen the text copy and rebuild the binaries with Task 1's builder, then re-run Task 1's test.

- [ ] **Step 5: Commit** `git add src/test/resources/eval src/test/java/com/ragcapstone/eval` then `git commit -m "test(eval): add reviewed evaluation dataset"`.

### Task 3 [RagCapstone]: `ragas_eval.py` foundation: config, dependencies, validation, self-test harness

**Files:**
- Create: `eval/ragas_eval.py`, `eval/eval-config.yml`, `eval/requirements.in`, `eval/requirements.txt`
- Modify: `.gitignore` (add `eval/.venv/`, `eval/out/`, `eval-result.json`), `THIRD_PARTY_NOTICES.md` (a "Python evaluation dependencies (TKT-7)" table with the dependency-check rows above, and Apache-2.0/MIT/BSD-3-Clause required-notice lines)

**Interfaces:**
- Produces (module `eval/ragas_eval.py`; later tasks use these exact names):
  - Constants `CONFIG_PATH`, `DATASET_PATH` and `DOCUMENTS_DIR` (`eval/eval-config.yml`, `src/test/resources/eval/eval-dataset.json`, `src/test/resources/eval/documents/`), resolved from the script's own location.
  - `class EvalError(Exception)`: `reason: str` is a short text with no data in it.
  - `@dataclass(frozen=True) class Item`: `id, question, ground_truth: str; ground_truth_context: tuple[str, ...]; kind: str; documents: tuple[str, ...]`; property `answerable -> bool`.
  - `load_config(path: Path) -> dict`, `load_dataset(path: Path, config: dict) -> list[Item]`, `read_keys(environ: Mapping[str, str]) -> tuple[str, str]` (RAG key, Gemini key), `check_base_url(url: str) -> str` (returns the URL without a trailing slash), `configure_logging() -> None`, `error_report(label: str, started_at: str, reason: str) -> dict`, `main(argv: list[str] | None = None) -> int`.
  - `SELF_TESTS: list[Callable[[], None]]` and the decorator `@self_test`; `run_self_tests() -> int` prints `PASS <name>` or `FAIL <name>: <exception class>` per case and returns 0 or 1.
- Python imports at module top only `argparse, json, logging, math, re, sys, time, dataclasses, pathlib, urllib.parse, collections.abc, datetime`, plus `yaml`, `httpx` and `tiktoken`; `ragas` and `langchain_google_genai` are imported lazily inside Task 5's scorer so `--self-test` needs neither.

- [ ] **Step 1: Create the Python environment and lock the dependencies.** `python3.12 -m venv eval/.venv`; `eval/.venv/bin/pip install pip-tools==7.7.0` (Windows: `eval\.venv\Scripts\`). Write `eval/requirements.in`:

```
ragas==0.4.4
langchain-google-genai==4.6.1
httpx==0.29.0
tiktoken==0.14.0
PyYAML==6.0.5
```

Run `pip-compile --generate-hashes --allow-unsafe --output-file eval/requirements.txt eval/requirements.in` and `pip install --require-hashes -r eval/requirements.txt`. Both lock files are committed (OSS-12); never use `--no-deps` or any flag that skips hash checks (OSS-08).

- [ ] **Step 2: Write `eval/eval-config.yml`** exactly as the design's Components section lists it (`judge`, `gate`, `targets`, `run`, `refusal-sentence`).

- [ ] **Step 3: Write the failing self-tests** (stub `ragas_eval.py` with only the harness first):

```python
@self_test
def config_and_dataset_load():
    config = load_config(CONFIG_PATH)
    assert config["gate"]["faithfulness"] == 0.80 and config["run"]["max-items"] == 100
    items = load_dataset(DATASET_PATH, config)
    assert sum(i.answerable for i in items) >= 20 and sum(not i.answerable for i in items) >= 3

@self_test
def dataset_rules_enforced():   # each mutated copy of a valid dict raises EvalError
    # duplicate id; reviewed false; missing ground_truth; unknown kind; unanswerable with documents;
    # fewer than 20 answerable; more than max-items; a named document missing from documents/

@self_test
def keys_missing_are_named_never_valued():
    try: read_keys({"RAG_API_KEY": "k" * 32})
    except EvalError as e: assert "GEMINI_API_KEY" in e.reason and "k" * 32 not in e.reason

@self_test
def base_url_loopback_only():
    for ok in ("http://127.0.0.1:8080", "http://localhost:8080/", "http://[::1]:8080"): check_base_url(ok)
    for bad in ("http://127.0.0.1@example.org", "http://example.org@127.0.0.1", "file:///etc/passwd",
                "http://localhost.example.org", "http://10.0.0.5:8080", "ftp://127.0.0.1"):
        # each raises EvalError
```

- [ ] **Step 4: Run** `eval/.venv/bin/python eval/ragas_eval.py --self-test`. Expected: FAIL lines for the four cases (`NameError` or `AttributeError`).

- [ ] **Step 5: Implement the interfaces above.** `load_dataset` enforces the design's dataset rules: version 1; unique non-blank `id`; non-blank `question` and `ground_truth`; `kind` in the three values; `reviewed is True`; `documents` all present in `src/test/resources/eval/documents/`; unanswerable items have empty `documents` and `ground_truth_context` and `ground_truth` equal to the config's `refusal-sentence`; at least 20 answerable and 3 unanswerable; at most `run.max-items` items. `check_base_url` uses `urllib.parse.urlsplit`: scheme `http` or `https`, no username or password, and `hostname` (not a prefix test) in `{127.0.0.1, ::1, localhost}`. `configure_logging` sets `ragas`, `langchain`, `httpx` and `httpcore` loggers to WARNING. `main` parses the design's CLI (`--base-url` default `http://127.0.0.1:8080`, `--skip-ingest`, `--label` default `adhoc`, `--out`, `--self-test`); with `--self-test` it returns `run_self_tests()`; any `EvalError` before scoring prints `error_report(...)` as JSON to stdout and to `--out`, and returns 2. Paths are relative to the repo root (resolved from the script's own location), never the working directory. Never put exception messages or values in `reason`.

- [ ] **Step 6: Run** `eval/.venv/bin/python eval/ragas_eval.py --self-test`. Expected: four `PASS` lines, exit code 0. Then `python eval/ragas_eval.py --base-url http://example.org` prints an error report with `"exitCode": 2` and exits 2.

- [ ] **Step 7: Commit** `git add eval .gitignore THIRD_PARTY_NOTICES.md` then `git commit -m "feat(eval): add ragas_eval.py foundation and hash-locked dependencies"`.

### Task 4 [RagCapstone]: `ragas_eval.py` ingest and query client

**Files:**
- Modify: `eval/ragas_eval.py`

**Interfaces:**
- Consumes: `Item`, `EvalError`, `load_config` (Task 3); the app contracts of TKT-3 (`POST /api/ingest`) and TKT-5 (`POST /api/query`), see the design's Interfaces.
- Produces:
  - `class Pacer`: `__init__(self, per_minute: int, clock=time.monotonic, sleep=time.sleep)`, `wait(self) -> None` (sleeps until `60 / per_minute` seconds after the previous call).
  - `@dataclass class Api`: `client: httpx.Client; base_url: str; headers: Mapping[str, str]; pacer: Pacer; sleep: Callable[[float], None] = time.sleep` (keeps every function at 3 parameters or fewer).
  - `ingest_corpus(api: Api) -> None`: uploads every file in `documents/` as multipart part `file`; any non-2xx, any transport error, or `data.quarantinedChunkCount > 0` raises `EvalError("ingest failed: <file name>: <error code or class>")`.
  - `@dataclass class QueryResult`: `item_id: str; answer: str; prompt_chunks: list[str]; retrieved_count: int; prompt_chunk_count: int; cited_count: int; latency_ms: int; error: str | None`.
  - `ask(api: Api, item: Item) -> QueryResult`: never raises; failures come back in `error` (the app's `error.code`, `HTTP_<status>`, `BAD_RESPONSE`, or the httpx exception class name).
  - `strip_markers(answer: str) -> str` (removes every `[Sources: …]` marker, then trims), `prompt_chunks(retrieved: list[dict]) -> list[str]` (the `text` of chunks whose `number` is not null, in the order received), `retry_after_seconds(header: str | None) -> float`.

- [ ] **Step 1: Write the failing self-tests** with an `Api` whose `client` is a fake object returning canned `httpx.Response` objects built in the test (`httpx.Response(200, json=...)`, `request=httpx.Request(...)`), and whose `sleep` is a recording fake:

```python
@self_test
def markers_are_stripped_and_prompt_chunks_chosen():
    assert strip_markers("Refunds take 30 days. [Sources: 1, 2]") == "Refunds take 30 days."
    chunks = [{"number": 2, "text": "b"}, {"number": None, "text": "dropped"}, {"number": 1, "text": "a"}]
    assert prompt_chunks(chunks) == ["b", "a"]        # score order kept, dropped chunk left out

@self_test
def pacer_spaces_calls():                              # fake clock and sleep: 24 per minute -> 2.5 s between calls

@self_test
def retry_after_is_bounded():
    assert retry_after_seconds("7") == 7 and retry_after_seconds(None) == 5
    assert retry_after_seconds("abc") == 5 and retry_after_seconds("0") == 5 and retry_after_seconds("9999") == 60

@self_test
def rate_limited_query_retries_three_times_then_fails():   # 429 x4 -> error "RATE_LIMITED", fake sleep called 3 times
@self_test
def query_success_parses_fields():     # answer, retrievedChunks, sources count, latencyMs; cited_count = sources length
@self_test
def bad_response_body_is_query_failed():  # 200 with "not json", with {"data": {}}, with {"data": {"answer": 5}} -> error "BAD_RESPONSE"
@self_test
def ingest_problems_stop_the_run():       # a 500, a quarantinedChunkCount of 1, and a timeout each raise EvalError naming the file only
```

- [ ] **Step 2: Run** `--self-test`. Expected: seven new `FAIL` lines.

- [ ] **Step 3: Implement** the interfaces. Requests send `X-API-Key` only in the headers mapping built once in `run` (Task 6), never logged. `ask` body is `{"question": item.question, "includeAllChunks": true}`. A 429 sleeps `retry_after_seconds(response.headers.get("Retry-After"))` and retries up to 3 times, logging at WARNING with the item id only. Treat any 4xx/5xx other than 429 as an item error (`response.json()["error"]["code"]` when present, else `HTTP_<status>`); decode failures and wrong shapes give `BAD_RESPONSE`. `retrieved_count` is `len(retrievedChunks)`, `prompt_chunk_count` the number with a non-null `number`. Catch `httpx.HTTPError` and report `type(e).__name__`, never `str(e)`.

- [ ] **Step 4: Run** `--self-test`. Expected: all cases `PASS`, exit 0.

- [ ] **Step 5: Commit** `git add eval/ragas_eval.py` then `git commit -m "feat(eval): add paced ingest and query client to ragas_eval.py"`.

### Task 5 [RagCapstone]: `ragas_eval.py` judge input guard, scoring and refusal check

**Files:**
- Modify: `eval/ragas_eval.py`

**Interfaces:**
- Consumes: `Item`, `QueryResult`, `strip_markers`, config dict (Tasks 3–4).
- Produces:
  - `METRICS = ("contextPrecision", "faithfulness", "answerRelevancy")`.
  - `@dataclass(frozen=True) class JudgeInput`: `item_id: str; question: str; answer: str; contexts: list[str]; ground_truth: str`.
  - `Scorer = Callable[[list[JudgeInput]], list[dict[str, float | None]]]` (one dict per input, keyed by `METRICS`, `None` or NaN where the judge produced nothing; may raise, which means every metric of every input failed).
  - `@dataclass class ScoringFailure`: `id: str; metric: str; reason: str` (`NOT_A_NUMBER`, `OUT_OF_RANGE`, `INPUT_TOO_LARGE`, `JUDGE_ERROR`, `QUERY_FAILED`).
  - `count_judge_tokens(inp: JudgeInput) -> int` (cl100k over question + answer + every context + ground truth), `valid_score(value: object) -> str | None` (returns the failure reason, or `None` when the value is a finite number in [0, 1]), `is_refused(answer: str, sentence: str) -> bool` (trimmed exact equality), `score_answerable(items: list[tuple[Item, QueryResult]], config: dict, scorer: Scorer) -> tuple[dict[str, dict[str, float]], list[ScoringFailure]]` (scores by item id, failures), `ragas_scorer(config: dict, gemini_key: str) -> Scorer`.

- [ ] **Step 1: Write the failing self-tests** (a fake `Scorer` returns canned dicts):

```python
@self_test
def refusal_is_exact():
    s = "I don't have enough information to answer this."
    assert is_refused("  " + s + "\n", s) and not is_refused(s.replace("'", "’"), s)
    assert not is_refused(s + " [Sources: 1]", s) and not is_refused("I do not have enough information.", s)

@self_test
def invalid_scores_become_scoring_failures():
    assert valid_score(0.5) is None and valid_score(0) is None and valid_score(1.0) is None
    assert valid_score(float("nan")) == "NOT_A_NUMBER" and valid_score(None) == "NOT_A_NUMBER"
    assert valid_score(1.2) == "OUT_OF_RANGE" and valid_score(-0.1) == "OUT_OF_RANGE" and valid_score(float("inf")) == "OUT_OF_RANGE"

@self_test
def oversized_input_is_not_sent_to_the_judge():   # > 8000 tokens -> INPUT_TOO_LARGE for all 3 metrics; fake scorer never saw it

@self_test
def query_failed_items_are_scoring_failures():    # QueryResult.error set -> QUERY_FAILED x3, not sent

@self_test
def no_prompt_chunks_scores_zero():               # prompt_chunks == [] -> all three metrics 0.0, not sent to the judge, no failure

@self_test
def judge_error_fails_every_metric():             # scorer raises -> JUDGE_ERROR for each metric of each input

@self_test
def markers_are_removed_before_judging():         # the JudgeInput.answer the fake scorer receives has no "[Sources"
```

- [ ] **Step 2: Run** `--self-test`. Expected: seven new `FAIL` lines.

- [ ] **Step 3: Implement the pure functions** as described. `score_answerable` splits items into: query errors (failure `QUERY_FAILED`), no prompt chunks (0.0 each), too large (failure `INPUT_TOO_LARGE`), and the rest, sent to the scorer in one batch; each returned value goes through `valid_score`.

- [ ] **Step 4: Implement `ragas_scorer`** (the only place `ragas` and `langchain_google_genai` are imported; the cases above never reach it). Build one `EvaluationDataset` of `SingleTurnSample(user_input, retrieved_contexts, response, reference)`; the judge is `LangchainLLMWrapper(ChatGoogleGenerativeAI(model=judge.model, temperature=judge.temperature, <key parameter of the pinned version>=gemini_key))`; embeddings are `LangchainEmbeddingsWrapper(GoogleGenerativeAIEmbeddings(model="models/" + judge.embedding-model, <key parameter>=gemini_key))`; call `ragas.evaluate(dataset, metrics=[LLMContextPrecisionWithReference(), Faithfulness(), ResponseRelevancy()], llm=…, embeddings=…, run_config=RunConfig(max_workers=judge.max-workers, timeout=judge.timeout-seconds, max_retries=judge.max-retries), raise_exceptions=False, show_progress=False)` and map `result.scores` (metric column names `llm_context_precision_with_reference`, `faithfulness`, `answer_relevancy`) to `METRICS`. Import the three metrics from `ragas.metrics` inside `warnings.catch_warnings()` that ignores that module's `DeprecationWarning` (version pinned; removal is v1.0). Check the key parameter name and the score column names against the installed packages (`pip show`, read the installed source); do not guess. The key never reaches a log or an exception text. Review the pinned version's prompt templates for the three metrics once and add the result as one sentence to the "Evaluating quality" README section (Task 10), per decision 24 (PI-19). This function is exercised only by the live run (Task 9); say so in a comment next to it.

- [ ] **Step 5: Run** `--self-test`. Expected: all cases `PASS`.

- [ ] **Step 6: Commit** `git add eval/ragas_eval.py` then `git commit -m "feat(eval): add judge input guard, RAGAS scorer and refusal check"`.

### Task 6 [RagCapstone]: `ragas_eval.py` aggregation, gate, report and exit codes (AC2, AC3)

**Files:**
- Modify: `eval/ragas_eval.py`

**Interfaces:**
- Consumes: everything from Tasks 3–5 (`Api` from Task 4).
- Produces:
  - `aggregate(scores: dict[str, dict[str, float]], answerable_count: int) -> dict[str, float | None]` (mean per metric over valid values, 4 decimals).
  - `evaluate_gate(metrics: dict, refused: dict[str, bool], config: dict) -> dict` (the report's `gate` object including `failures` strings `"faithfulness 0.76 < 0.80"` and `"q22 (unanswerable) was answered"`).
  - `@dataclass class RunContext`: `config: dict; scorer: Scorer; label: str; started_at: str`.
  - `build_report(results: list[tuple[Item, QueryResult]], scores: ScoreSet, context: RunContext) -> dict` in the exact shape of the design's Interfaces section (`label, startedAt, durationSeconds, judge, dataset, metrics, targets, gate, scoringFailures, items`); `ScoreSet` is a small dataclass holding the scores, failures and refusals; `documentTypes` comes from the item's document extensions (`pdf, docx, pptx, html`).
  - `run_items(items: list[Item], api: Api, context: RunContext) -> tuple[dict, int]`: asks every item, scores, builds the report and returns it with the exit code (no ingest, no environment, no files), so the self-tests drive the whole scoring flow with fakes.
  - `run(args: argparse.Namespace, environ: Mapping[str, str], client: httpx.Client) -> tuple[dict, int]`: the design's full step list (validate, keys, base URL, optional `ingest_corpus`, `run_items` with `ragas_scorer`), returning the report and exit code.
  - `exit_code(report: dict, failure_ratios: dict[str, float], config: dict) -> int`: 2 when any metric's failure ratio is above `run.max-scoring-failure-ratio`, else 0 when `gate.passed`, else 1.
  - `main` now runs `run` with a real `httpx.Client(timeout=run.request-timeout-seconds)` and writes the report as JSON to stdout and to `--out`.

- [ ] **Step 1: Write the failing self-tests** (fake `Api`, fake scorer, a small hand-built list of `Item(...)` (4 answerable, 1 unanswerable) passed straight to `run_items`, so the 20-item dataset rule never applies; config loaded from `eval-config.yml`; `run` itself is covered only by the live run):

```python
@self_test
def averages_exclude_failures_and_round(): # aggregate({"a": {"faithfulness": 0.5}, "b": {"faithfulness": 1.0}}, 3) -> 0.75 for faithfulness
@self_test
def targets_never_affect_the_gate():       # cp 0.72 faithfulness 0.82: gate.passed True, targets met False for both
@self_test
def gate_failures_and_exit_codes():
    # passes -> 0; faithfulness 0.76 -> 1 and failures == ["faithfulness 0.76 < 0.80"];
    # cp 0.69 -> 1; an answered unanswerable item -> 1 and its id in failures
@self_test
def too_many_scoring_failures_exit_2():    # 3 of 20 failing one metric (15%) -> 2, never 1 or 0; exactly 2 of 20 (10%) is allowed
@self_test
def unanswerable_query_failure_counts_as_not_refused():   # QUERY_FAILED on an unanswerable item -> gate fails
@self_test
def report_holds_no_text():
    # question "Q-SECRET-TEXT", answer "A-SECRET-TEXT", chunk "C-SECRET-TEXT", error message "M-SECRET-TEXT" fed through run_items;
    # json.dumps(report) contains none of them; items[].error is a code or class name
@self_test
def exit_2_report_shape():                 # {"label", "startedAt", "error", "exitCode": 2}
```

- [ ] **Step 2: Run** `--self-test`. Expected: seven new `FAIL` lines.

- [ ] **Step 3: Implement** `aggregate`, `evaluate_gate`, `build_report`, `exit_code`, `run_items` (ask every item; `score_answerable`; refusal check on the unanswerable ones; aggregate; report) and `run` (order: validate config, dataset, keys, base URL; unless `--skip-ingest`, `ingest_corpus`; `run_items`). Failure ratio for a metric is the number of answerable items with a failure for that metric divided by the number of answerable items. Metric values and `durationSeconds` rounded as the design says; `ragasVersion` from `importlib.metadata.version("ragas")`, `"not installed"` when absent (self-test).

- [ ] **Step 4: Run** `--self-test`. Expected: all cases `PASS`, exit 0, and the output lists no question, answer or chunk text.

- [ ] **Step 5: Live smoke, by hand when a stack and keys are available** (not a pass condition here; Task 9 does the real runs): `docker compose up -d`, start the app, `python eval/ragas_eval.py --label smoke --out eval/out/smoke.json`. If no key is available, say so in the final report; do not fake output.

- [ ] **Step 6: Commit** `git add eval/ragas_eval.py` then `git commit -m "feat(eval): add aggregation, gate, report and exit codes to ragas_eval.py"`.

### Task 7 [RagCapstone]: `run_rag_evals` MCP tool (AC6)

**Files:**
- Create: `src/main/java/com/ragcapstone/config/McpEvalProperties.java`, `src/main/java/com/ragcapstone/mcp/RagEvalTool.java`, `src/main/java/com/ragcapstone/mcp/RagEvalResult.java`
- Modify: `src/main/java/com/ragcapstone/mcp/McpToolsConfig.java` (add `RagEvalTool` to the `toolObjects(...)` list, whatever tools are registered there by then; add `@EnableConfigurationProperties(McpEvalProperties.class)`), `src/main/resources/application.yml` (add `rag.mcp.eval.*` next to the `rag.mcp.app-base-url` that TKT-3 added), `.mcp.json` (add `GEMINI_API_KEY` and `RAG_API_KEY` as `${VAR}` entries to `env` when TKT-3/TKT-4 have not), `src/test/java/com/ragcapstone/mcp/McpServerIT.java` (add `run_rag_evals` to the expected tool names), `src/test/java/com/ragcapstone/mcp/McpConfigFileTest.java` (the two names join the exact key list it asserts)
- Test: `src/test/java/com/ragcapstone/mcp/RagEvalToolTest.java`, `src/test/java/com/ragcapstone/config/McpEvalPropertiesTest.java`

**Interfaces:**
- Consumes: `rag.mcp.app-base-url` (TKT-3, injected as `@Value("${rag.mcp.app-base-url}")`; TKT-3's own properties class is not used, so this task does not depend on its name).
- Produces:
  - `@Validated @ConfigurationProperties(prefix = "rag.mcp.eval") record McpEvalProperties(String pythonExecutable, @NotBlank String script, @NotNull Duration timeout, @Positive int maxOutputBytes)`; `pythonExecutable` blank means the platform default (`eval/.venv/bin/python`, `eval\.venv\Scripts\python.exe` on Windows), plus an `@AssertTrue` that `timeout` is positive. `application.yml`: `python-executable: ""`, `script: eval/ragas_eval.py`, `timeout: 15m`, `max-output-bytes: 1048576`.
  - `record RagEvalResult(int exitCode, JsonNode report, String error)`: `exitCode` is -1 when no child ran.
  - `RagEvalTool`: `@Component @Profile("mcp")`; public constructor `(McpEvalProperties properties, @Value("${rag.mcp.app-base-url}") String appBaseUrl)` marked `@Autowired`, package-private constructor `(McpEvalProperties, String appBaseUrl, Map<String, String> environment, Path workingDirectory)` for tests; `@Tool(name = "run_rag_evals", description = "Runs the RAGAS evaluation against the running app and returns context precision, faithfulness and answer relevancy. Scores only, never text.") public RagEvalResult runRagEvals(@ToolParam(required = false, description = "Skip re-ingesting the corpus") Boolean skipIngest)`.

- [ ] **Step 1: Write the failing tests.** `RagEvalToolTest` uses a stub "interpreter": `System.getProperty("java.home")/bin/java` as `pythonExecutable` and a temp `Stub.java` (Java's single-file launcher) as `script`, so it works on every OS; each test writes the stub source it needs into a temp folder (one containing a space) and a `McpEvalProperties` with a 2 s timeout. The stub prints a JSON report to stdout. Cases:

```java
@Test void returnsTheParsedReportAndExitCode()        // stub prints {"label":"x","metrics":{}} and exits 0 -> exitCode 0, report.label "x", error null
@Test void missingInterpreterIsReported()              // error starts "Python environment not found at"; exitCode -1; nothing launched
@Test void eachMissingKeyIsNamed()                     // environment without GEMINI_API_KEY -> "GEMINI_API_KEY is not set"; then RAG_API_KEY
@Test void childEnvironmentHoldsOnlyAllowedVariables() // stub prints System.getenv().keySet(); assert keys within {PATH, SYSTEMROOT, GEMINI_API_KEY, RAG_API_KEY}; parent had many more
@Test void argumentsAreAnArgumentList()                // stub echoes args: --base-url <url>, --out <temp file>; --skip-ingest present only when asked; a base URL with "&;" is passed as one argument
@Test void hangingChildIsKilledAtTheTimeout()          // error "evaluation timed out after 2s"; the stub process is not alive afterwards
@Test void outputOverTheCapIsRefused()                 // maxOutputBytes 1000, stub prints 5000 bytes -> error starts "output exceeded"; child killed
@Test void secondCallWhileRunningIsRefused()           // first call blocked in the stub; second returns "an evaluation is already running"; a third call after the first finishes runs normally (lock released)
@Test void unparsableOutputGivesNullReport()           // report null, error non-null, exitCode kept
@Test void scriptReportedErrorIsReturned()             // exit 2 and {"error":"app not reachable at 127.0.0.1:8080","exitCode":2} -> error equals that text
@Test void stderrFloodDoesNotHang()                    // stub writes 5 MB to System.err, then a report; completes within the timeout
@Test void scriptPathWithSpaceWorks()                  // covered by the temp folder name; assert the call succeeded
@Test void nothingReachesTheServersStdout()            // System.out captured around the call is empty; no key value appears in any returned field
```

`McpEvalPropertiesTest` (ApplicationContextRunner with `ConfigDataApplicationContextInitializer`, as `EmbeddingModelInfoToolTest` does): defaults bind to `15m`, `1048576`, `eval/ragas_eval.py`, blank interpreter; a zero timeout fails validation. `McpServerIT` and `McpConfigFileTest` edits are made now and fail until the tool and `.mcp.json` exist.

- [ ] **Step 2: Run** `./mvnw -q test -Dtest=RagEvalToolTest,McpEvalPropertiesTest,McpConfigFileTest`. Expected: FAIL (classes missing).

- [ ] **Step 3: Implement `McpEvalProperties`, the yml entries, `.mcp.json`, and `RagEvalResult`.**

- [ ] **Step 4: Implement `RagEvalTool.runRagEvals`**, one private method per step: (1) `tryLock` on a `ReentrantLock` field, refusal text above, `unlock` in `finally`; (2) check the interpreter exists and is executable (resolved against `workingDirectory`), then both keys, before anything launches; (3) build the argument list `[python, script, "--base-url", appBaseUrl, "--out", tempFile, ("--skip-ingest")?]` with `ProcessBuilder`, no shell, `environment().clear()` then copy `PATH`, `SYSTEMROOT` (when set), `GEMINI_API_KEY`, `RAG_API_KEY`, `redirectError(Redirect.DISCARD)`, close the child's stdin at once; (4) read stdout on a separate thread into a buffer that stops at `maxOutputBytes + 1` (over the cap: kill the child, return the error); (5) `process.waitFor(timeout)`, on timeout `destroyForcibly()` and join the reader; (6) parse stdout with Jackson, delete the temp file in `finally`; (7) the script's own `error` field becomes the result's `error` when the exit code is not 0 or 1. Every exception is caught at the tool boundary and returned as `error` with a fixed text; log one line at WARN to `logs/mcp.log` (exit code and reason only, no output and no keys, `LoggerFactory`). The error texts are exactly the design's list; render the timeout as whole minutes when divisible (`15m`) else seconds (`2s`), and the cap as `1 MB` when it is 1,048,576 bytes else `<n> bytes`.

- [ ] **Step 5: Register the tool** in `McpToolsConfig` and run `./mvnw -q test -Dtest=RagEvalToolTest,McpEvalPropertiesTest,McpConfigFileTest`. Expected: PASS. Then `./mvnw verify` (needs a container runtime for `McpServerIT`). Expected: BUILD SUCCESS, `McpServerIT` lists `run_rag_evals`.

- [ ] **Step 6: Commit** `git add src .mcp.json` then `git commit -m "feat(mcp): add run_rag_evals tool"`.

### Task 8 [RagCapstone]: CI quality gate workflow (AC4)

**Files:**
- Create: `.github/workflows/rag-eval.yml`
- Test: `src/test/java/com/ragcapstone/eval/RagEvalWorkflowTest.java`

**Interfaces:**
- Consumes: `eval/ragas_eval.py` CLI and exit codes (Tasks 3–6); `docker-compose.yml`; `target/ragcapstone.jar`.
- Produces: the check named `rag-eval` (job id `rag-eval`).

- [ ] **Step 1: Write the failing test** `RagEvalWorkflowTest`. Parse the file with SnakeYAML (`new Yaml().load`); YAML 1.1 reads the key `on` as `Boolean.TRUE`, so read it with `workflow.get(Boolean.TRUE)`. Cases:

```java
@Test void triggersOnTheFourServicesTheEvalFilesAndManualRuns()
    // pull_request.types == opened, synchronize, reopened; paths contain "**/ChunkingService.java", "**/RetrievalService.java",
    // "**/ContextBuilderService.java", "**/GenerationService.java", "eval/**", "src/test/resources/eval/**", ".github/workflows/rag-eval.yml"; workflow_dispatch present
@Test void permissionsAreContentsReadOnly()           // permissions == {contents: read}; nothing at job level widens it
@Test void everyActionIsPinnedToAFullSha()            // each "uses:" matches ^[^@]+@[0-9a-f]{40}( |$)
@Test void secretCheckIsTheFirstStepAndFailsClosed()  // steps[0].run contains "GEMINI_API_KEY", "exit 1" and "Pull requests from forks don't receive secrets"
@Test void selfTestRunsBeforeTheRealRun()             // index of "--self-test" step < index of the step running ragas_eval.py with "--label ci"
@Test void freshDatabaseAndInstallWithHashes()        // a step contains "docker compose up -d --wait"; the pip step contains "--require-hashes"
@Test void cleanupAlwaysRuns()                        // last step has if: always() and contains "docker compose down -v"
@Test void noSecretIsEchoed()                         // no run line has "echo" with GEMINI_API_KEY, RAG_API_KEY, POSTGRES_PASSWORD, RAG_APP_PASSWORD or RAG_READONLY_PASSWORD
                                                      // unless the same line has "::add-mask::" or ">> \"$GITHUB_ENV\""; generated values are masked
@Test void timeoutAndConcurrencyAreSet()              // timeout-minutes 30; concurrency.cancel-in-progress true
@Test void artifactsHaveRetention()                   // eval-result.json 30 days, app log 7 days
```

- [ ] **Step 2: Run** `./mvnw -q test -Dtest=RagEvalWorkflowTest`. Expected: FAIL (file missing).

- [ ] **Step 3: Write `rag-eval.yml`** following the design's step list one for one: (1) secret check; (2) checkout, Temurin 21 with the Maven cache, `./mvnw -B -DskipTests package`; (3) generate `POSTGRES_PASSWORD`, `RAG_APP_PASSWORD`, `RAG_READONLY_PASSWORD`, `RAG_API_KEY` with `openssl rand -hex 32`, `::add-mask::` each, write them and `DB_URL=jdbc:postgresql://127.0.0.1:5432/rag`, `DB_USERNAME=rag_app`, `DB_PASSWORD=<RAG_APP_PASSWORD>` to `$GITHUB_ENV`; (4) `docker compose up -d --wait`; (5) start `java -jar target/ragcapstone.jar` in the background (PID in a file, log to a file, `GEMINI_API_KEY` from the secret on this step only) and poll `/actuator/health` for `UP` for at most 120 s; (6) Python 3.12 and `pip install --require-hashes -r eval/requirements.txt`; (7) `python eval/ragas_eval.py --self-test` then `python eval/ragas_eval.py --label ci --out eval-result.json` (secrets on this step only); (8) write the metrics, gate and refusals as a table to `$GITHUB_STEP_SUMMARY` with `jq` on the report (`jq` is on the runner; no extra Python), upload `eval-result.json` (`if: always()`, `if-no-files-found: ignore`, 30 days) and the app log (`if: failure()`, 7 days); (9) `if: always()` stop the app from the PID file and `docker compose down -v`. Pin each action by resolving the latest stable release tag's commit SHA (`gh api repos/<owner>/<repo>/git/ref/tags/<tag>`, dereferencing an annotated tag), with the tag in a trailing comment. Actions needed: checkout, setup-java, setup-python, upload-artifact.

- [ ] **Step 4: Run** `./mvnw -q test -Dtest=RagEvalWorkflowTest`. Expected: PASS. If `actionlint` is installed, run it too.

- [ ] **Step 5: Commit** `git add .github src/test/java/com/ragcapstone/eval/RagEvalWorkflowTest.java` then `git commit -m "ci(eval): add RAG quality gate workflow"`.

### Task 9 [RagCapstone]: Recorded baseline: k=3 vs k=7, 50 vs 10 overlap (AC3, AC5)

**Files:**
- Create: `eval/baseline/README.md`, `eval/baseline/{k5-o50,k3-o50,k7-o50,k5-o10}.json`
- Test: `src/test/java/com/ragcapstone/eval/EvalBaselineTest.java`

**Interfaces:**
- Consumes: the report shape from Task 6; `rag.retrieval.top-k` (`RAG_RETRIEVAL_TOPK`) and `rag.chunking.overlap-tokens` (`RAG_CHUNKING_OVERLAPTOKENS`) through Spring relaxed binding.
- Produces: the four report files and `eval/baseline/README.md` with the comparison table (each metric per variant, difference from `k5-o50`, targets met, refusals, commit, date, judge model) and two or three plain sentences on what it shows.

- [ ] **Step 1: Write the failing test** `EvalBaselineTest`:

```java
@Test void fourReportsExistAndParse()                 // files k5-o50, k3-o50, k7-o50, k5-o10 .json; "label" equals the file stem
@Test void reportsCarryScoresOnly()                   // metrics.contextPrecision/faithfulness/answerRelevancy numeric in [0,1]; judge.model non-blank; no key named question, answer, text, contexts, chunks anywhere in the tree
@Test void readmeListsEveryVariantAndTheJudge()       // baseline README contains each label and the judge model name
```

- [ ] **Step 2: Run** `./mvnw -q test -Dtest=EvalBaselineTest`. Expected: FAIL (files missing).

- [ ] **Step 3: Record the four runs. This step needs a person with a `GEMINI_API_KEY` and a container runtime; if either is missing, stop and report it, never write numbers by hand or copy another run.** Per the README procedure (Task 10): `docker compose down -v && docker compose up -d`; for each variant start the app with the variant's settings (`k5-o50`: defaults; `k3-o50`: `RAG_RETRIEVAL_TOPK=3`; `k7-o50`: `RAG_RETRIEVAL_TOPK=7`; `k5-o10`: `RAG_CHUNKING_OVERLAPTOKENS=10`), run `python eval/ragas_eval.py --label <label> --out eval/baseline/<label>.json`, restart the app between variants (each run re-ingests; same names replace). Exit code 1 is fine for a baseline (it records a miss of the gate); exit 2 is not: fix the cause and re-run. AC3's targets are only reported (decision 5): record the result as it is and do not change settings.

- [ ] **Step 4: Write `eval/baseline/README.md`** from the four reports: the table, the commit hash the runs were made on, the date, and the plain sentences, including whether the AC3 targets were met.

- [ ] **Step 5: Run** `./mvnw -q test -Dtest=EvalBaselineTest`. Expected: PASS.

- [ ] **Step 6: Commit** `git add eval/baseline src/test/java/com/ragcapstone/eval/EvalBaselineTest.java` then `git commit -m "docs(eval): record the k and overlap baseline"`.

### Task 10 [RagCapstone]: README "Evaluating quality (RAGAS)"

**Files:**
- Modify: `README.md`
- Test: `src/test/java/com/ragcapstone/eval/EvalReadmeTest.java`

**Interfaces:**
- Consumes: everything above. Produces: the documentation Task 9's procedure points at.

- [ ] **Step 1: Write the failing test** `EvalReadmeTest`: the README has a heading `## Evaluating quality (RAGAS)`, and that section contains each of: `--require-hashes`, `eval/.venv`, `GEMINI_API_KEY`, `RAG_API_KEY`, `run_rag_evals`, `rag-eval`, `required check`, `docker compose down -v`, `RAG_RETRIEVAL_TOPK`, `RAG_CHUNKING_OVERLAPTOKENS`, `eval/baseline/`, the four labels, and the three exit codes (`0`, `1`, `2`).

- [ ] **Step 2: Run** `./mvnw -q test -Dtest=EvalReadmeTest`. Expected: FAIL.

- [ ] **Step 3: Write the section** covering: setting up `eval/.venv` from `requirements.txt` with `--require-hashes` (and `pip-tools` 7.7.0 to re-lock); running against the local app; what the metrics, targets, gate and exit codes mean; `run_rag_evals` (needs the venv, both keys exported in the shell Claude Code starts from, the app running); the CI workflow, the `GEMINI_API_KEY` repository secret, fork pull requests (a maintainer runs it manually) and why it is not a required check (GitHub leaves a path-filtered required check pending on PRs that don't match); the baseline procedure of Task 9 step 3 including the empty-database start; that numbers from a database holding other documents are not comparable; one sentence on the review of the pinned RAGAS prompt templates (Task 5). Add `RAG_API_KEY` to the environment table only if TKT-3 has not.

- [ ] **Step 4: Run** `./mvnw -q test -Dtest=EvalReadmeTest`, then the full `./mvnw verify` and `./mvnw spotless:check`. Expected: PASS and BUILD SUCCESS.

- [ ] **Step 5: Commit** `git add README.md src/test/java/com/ragcapstone/eval/EvalReadmeTest.java` then `git commit -m "docs(eval): document the RAGAS evaluation"`.

---

## Self-Review

- **Spec coverage.** Dataset and corpus and their JUnit checks: Tasks 1–2 (AC1). Script, CLI, ingest, paced queries, contexts and markers, metrics, refusal check, report, exit codes, scoring failures, `--self-test` cases: Tasks 3–6 (AC2, AC3 reporting). CI workflow and its structure test: Task 8 (AC4). Baseline files, README procedure and Java check: Tasks 9–10 (AC5). `run_rag_evals`, properties, `.mcp.json`, `McpServerIT` and `McpConfigFileTest` edits: Task 7 (AC6). `.gitignore`, hash-locked requirements, notices: Task 3. Decision 24 (prompt-template review): Task 5 step 4. Decision 25 (no PI-18 check): out of scope list. Nothing in the design is left without a task.
- **Corrections found while planning.** The design allows `example.com` addresses in the corpus, but its own test (no PII hit) would fail on them, so the corpus has no addresses (Global Constraints). `RAG_API_KEY` and `rag.mcp.app-base-url` come from TKT-3, so Task 7 reads the URL with `@Value` rather than TKT-3's class. Neither changes the design.
- **Type consistency.** `Item`, `QueryResult`, `JudgeInput`, `ScoringFailure`, `Scorer` and `METRICS` are defined once (Tasks 3–5) and used with the same names in Task 6; `EvalFiles` (Task 1) is used by Tasks 2 and 9; `McpEvalProperties`, `RagEvalResult` and `RagEvalTool` names are the same in Task 7's files, interfaces and tests.
- **Proportion.** The plan decides names, signatures, values and tests; bodies are left to the implementer except where an algorithm is not determined by them.
