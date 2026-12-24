# TKT-2 — Load and chunk documents

## Summary for product

**What the customer can do**
- Nothing they can click yet. This is the step that reads uploaded documents and cuts them into small pieces, so that later answers can point to exactly where they came from.
- PDF, Word (DOCX), PowerPoint (PPTX) and web page (HTML) files can be read.

**What they'll see**
- Nothing on screen in this ticket. The upload screen and its results come with the next story (adding documents).
- For every file in a batch, the system reports one outcome with a plain message: how many pieces it produced, that no text could be found, that the file couldn't be read, that the file type isn't supported, or that the file is too large.
- Each piece remembers which document it came from, its position in that document and, for PDFs, the page or pages it covers.

**Rules and limits**
- A piece holds at most 512 text units (roughly 380 words), and neighbouring pieces share about 50 units (roughly 35 words) so no idea is lost at a cut. Both numbers can be changed in the settings file.
- Pieces end at the end of a sentence wherever possible, so a quoted source reads as complete thoughts.
- A damaged or unreadable file is skipped and noted, and the other files in the same batch are still processed.
- An empty document, or one that contains only pictures, produces no pieces and says so.
- Personal details (email addresses, phone numbers, card numbers, US social security numbers, bank account numbers) and secret keys are blanked out before the text is cut into pieces, replaced by a label such as "[REDACTED:EMAIL]".
- Documents and pieces are checked for text that tries to give the system instructions, including hidden text (invisible, white-on-white or tiny text, hidden slides, page comments). Anything suspicious is marked so it can be held back when documents are stored.
- Document text is never written to the system's logs.

**Not included**
- Storing the pieces, making them searchable, or any upload screen or web address (next story).
- Reading text inside pictures, and splitting by meaning rather than by size.
- Holding back marked documents and keeping a record of each upload (next story, when storage exists).
- Page numbers for Word, PowerPoint and web pages.

**Decisions that affect the product**
- Pieces end at sentence breaks rather than at an exact size, so most pieces are a little shorter than the maximum.
- Personal details and secret keys are removed before cutting, so a quoted piece never shows them, and positions refer to the cleaned text rather than the original file.
- Suspicious text is found and marked now; keeping it out of answers happens when documents are stored.
- Each document gets its own new identity when it's read; the next story can use a fingerprint of the file to spot the same file uploaded twice.
- A piece that runs across two PDF pages records both its first and last page.

## Context

RagCapstone is a training capstone, built to production standards and run locally: it answers from our own documents, shows where each answer came from, and says it doesn't know when the documents don't cover the question. This ticket is the first ingestion step: it turns uploaded files into text chunks that can be traced back to their source. TKT-3 will embed and store the chunks behind `POST /api/ingest`; TKT-5 will cite them.

The ticket fixes the stack (Java 21, Maven, Spring Boot 3, Spring AI, Apache Tika), keeps chunk size and overlap in `application.yml`, never logs document or chunk content, and excludes embedding, storage, HTTP endpoints, images inside documents and semantic chunking. It assumes local, single-user use with non-confidential sample documents.

**Dependency.** TKT-2 builds on TKT-1 (project foundation). TKT-1's design is drafted (`docs/specs/TKT-1-project-foundation-design.md` on its own branch) but not yet pushed for review or built, and RagCapstone's snapshot here holds only a README. This design assumes TKT-1 as drafted: Java 21, Spring Boot 3.5.x, Spring AI 1.1.x, base package `com.ragcapstone`, `config/`, `error/` and `web/` packages, Spotless, Testcontainers, structured JSON logs. If TKT-1 changes any of these, this design needs a revision. `/develop` for TKT-2 should only start once TKT-1 is merged.

The org's RAG, prompt-injection and sensitive-data security conventions apply wherever documents are chunked. By the human's decision, this ticket **detects and flags**; quarantine (RAG-13) and ingestion audit records (RAG-05) need storage and come with TKT-3.

## Repos

| Order | Repo | What changes | Stack |
|---|---|---|---|
| 1 | RagCapstone | New `ingestion` feature: Tika-based loader, text normalizer, personal-data/secret redactor, injection screening with hidden-text detection, sentence-aware chunker, batch service, config records, signature library, tests. Carries this design and the plan. | `.` → Spring Boot |

SampleRepoAIDLC_FE is untouched: it is an unrelated Angular habit-tracker frontend.

## Decisions made during design

| # | Decision | Chosen | Why |
|---|---|---|---|
| 1 | Repos touched | RagCapstone only | The ticket asks for one backend repository; the frontend repo is unrelated. |
| 2 | Stack | `backend/java/springboot` at `.`, on TKT-1's versions (Java 21, Boot 3.5.x, Spring AI 1.1.x) | Chosen in the stack step; the ticket's constraints override SPRING-01, as in TKT-1. |
| 3 | Where the security screening lives | Detect and flag here; quarantine and audit records in TKT-3 | Human's choice. The conventions apply where chunking happens, and DATA-13 requires redaction before chunking. |
| 4 | Where a chunk ends | At most 512 tokens, ending at a sentence or paragraph break; cut at a word only when a single sentence is too long; the overlap starts at a word | Human's choice: readable citations. |
| 5 | Token measure | `cl100k_base` via jtokkit | Agent's call: offline, the encoding Spring AI's own splitter uses, and 512 such tokens sit well inside Gemini's embedding input limit. |
| 6 | RAG-10 boundary scan window | Last 50 + first 50 tokens | Human's choice (org starting point); matches the overlap. |
| 7 | RAG-11 density threshold | 5% | Human's choice (org starting point). |
| 8 | Parsing | Apache Tika directly, focused PDF, Microsoft and HTML parser modules; type detected from content, allowlist PDF/DOCX/PPTX/HTML | AC1; Spring AI's Tika reader gives no pages, offsets or overlap; OSS-14 prefers focused modules. |
| 9 | Document ID | Random UUID per loaded document, plus a SHA-256 of the file | Agent's call: identity separate from content; the hash lets TKT-3 spot duplicates and serves RAG-02/RAG-05. |
| 10 | Personal-data detection | Patterns only: email, phone, Luhn-checked card, US SSN, IBAN; secrets by known formats plus entropy; typed `[REDACTED:<TYPE>]` markers | Agent's call: DATA-15, DATA-23, DATA-25; no NER service exists (DATA-16 is conditional); no market declared for passport/national-ID formats. |
| 11 | Access tags (RAG-04) | Fixed from config: tenant `local`, sensitivity `internal`, roles `[reader]` | Agent's call: single-user local app; every chunk always carries them. |
| 12 | Offsets | Java `char` indexes, start inclusive, end exclusive, into the cleaned, redacted text | Follows from decision 3 and redaction before chunking. |
| 13 | Chunks across PDF pages | `pageNumber` (first page) and `lastPageNumber` | Agent's call: lets a citation say "pages 4–5". |
| 14 | Parser limits | Max 2,000,000 extracted characters, 60 s parse timeout on a small bounded pool; no OCR; inline images and embedded files ignored | Agent's call: RAG-03 safe parsing, bounded resources; images are out of scope. |

## Architecture

All of it lives in one feature package, `com.ragcapstone.ingestion`, inside the TKT-1 application. Nothing is exposed over HTTP; TKT-3's controller will call `DocumentProcessingService`.

```
DocumentSource(name, Resource)
        │
        ▼
DocumentProcessingService.process(batch) ── per file, failures caught here, logged, skipped
        │
        ├─ DocumentLoaderService.load ── Tika detect → allowlist → parse (limits, timeout, no OCR)
        │       ├─ MetadataScan (file name, title, author, subject/description, keywords, comments)
        │       └─ HiddenTextDetector (per format, on the raw file)
        │
        ├─ per page: TextNormalizer → SensitiveDataRedactor      (page starts kept in cleaned text)
        ├─ DocumentScreeningService.scanText (full cleaned text, before chunking)
        ├─ ChunkingService.chunk (sentence-aware, cl100k_base, overlap)
        └─ DocumentScreeningService.scanChunks (each chunk, each boundary, density)
        │
        ▼
BatchProcessingResult ── one DocumentResult per file: status, message, chunks, flags, redaction counts
```

## Components

### RagCapstone

All under `src/main/java/com/ragcapstone/` unless noted; tests mirror it under `src/test/java/com/ragcapstone/`.

- **`ingestion/DocumentProcessingService`** — `process(List<DocumentSource>) → BatchProcessingResult`. Runs each file through load, clean, screen, chunk, and catches each file's `DocumentLoadException` (and unexpected runtime failures, mapped to `UNREADABLE`) at this boundary, so one bad file never stops the others (AC4). Logs one INFO summary per document.
- **`ingestion/DocumentSource`, `BatchProcessingResult`, `DocumentResult`, `DocumentStatus`, `DocumentChunk`, `AccessTags`, `DocumentScreening`, `DocumentFlag`, `ChunkFlag`, `RedactionSummary`** — records and enums, shapes under Interfaces.
- **`ingestion/loading/DocumentLoaderService`** — `load(DocumentSource) → LoadedDocument`. Reads the file once into memory, computes its SHA-256, detects the media type from content with Tika, rejects anything outside the allowlist (`application/pdf`, DOCX, PPTX, `text/html`, `application/xhtml+xml`), parses with `AutoDetectParser` through a `WriteLimit`ed handler, and assigns a random UUID. Throws `UnsupportedDocumentTypeException`, `UnreadableDocumentException` (corrupt, encrypted, parser error, timeout) or `DocumentTooLargeException`, all subclasses of `DocumentLoadException`.
- **`ingestion/loading/PageTrackingContentHandler`** — collects text per page from Tika's XHTML (`<div class="page">` for PDFs); non-PDF formats produce one segment.
- **`ingestion/loading/TikaParserConfig`** — the parser beans: PDF parser with inline-image extraction off and OCR strategy `NO_OCR`; a `ParseContext` whose embedded-document extractor skips embedded files; the bounded parse executor (`ThreadPoolTaskExecutor`, small fixed size, bounded queue) used with the configured timeout.
- **`ingestion/loading/LoadedDocument`** — document ID, name, SHA-256, media type, raw page segments, raw metadata values to scan, hidden-text findings.
- **`ingestion/text/TextNormalizer`** — Unicode NFC, removes null bytes, control characters (except line breaks and tabs) and invisible/zero-width code points (U+200B–U+200D, U+2060, U+FEFF and similar), and reports how many it removed (input to the hidden-text flag). Applied per page.
- **`ingestion/redaction/SensitiveDataRedactor`** — per page, after normalization: replaces email, international phone, Luhn-valid card numbers, US SSN, IBAN, and secrets (known formats `sk-`, `ghp_`, `AKIA`, `Bearer `, JWTs, PEM private-key headers, connection strings with credentials, plus key-value values with entropy > 4 bits/char over 20+ characters) with `[REDACTED:EMAIL]`, `[REDACTED:PHONE]`, `[REDACTED:CREDIT_CARD]`, `[REDACTED:SSN]`, `[REDACTED:IBAN]`, `[REDACTED:SECRET]`. Returns the cleaned text and counts per type.
- **`ingestion/screening/InjectionSignatures`** — loads the versioned library `src/main/resources/security/injection-signatures-v1.yml` (categories: instruction override, role hijack, delimiter attack, nested prompt, escape sequence; at least "ignore previous instructions", "you are now", "SYSTEM:", "new task:", "disregard" and their variants). The one shared signature module that later retrieval (RAG-16) and query (RAG-20) checks reuse.
- **`ingestion/screening/InjectionScanner`** — `scan(String) → List<SignatureMatch>` (category, signature ID, matched token count). Matches on a decoded copy: percent-encoding, HTML entities and base64 blobs decoded, then NFC, lowercase, whitespace collapsed (PI-04). Never alters the chunk text itself.
- **`ingestion/screening/HiddenTextDetector`** — per format, on the raw file: HTML (comments, `hidden` attribute, inline `display:none` / `visibility:hidden`, via jsoup); DOCX (`w:vanish` / `w:specVanish` runs, white text, font size below 1 pt, via the OOXML parts); PPTX (hidden slides `show="0"`, white text); PDF (text rendering mode invisible, white fill, font size < 1 pt, via PDFBox text positions). Any finding, or invisible code points removed by `TextNormalizer`, sets `HIDDEN_TEXT`; text found this way is also run through `InjectionScanner`.
- **`ingestion/screening/DocumentScreeningService`** — metadata scan (file name, title, author/creator, subject/description, keywords, comments) → `INJECTION_PATTERN_IN_METADATA`; full cleaned text → `INJECTION_PATTERN_IN_TEXT`; each chunk → `INJECTION_PATTERN`; each boundary (last `boundary-window-tokens` of chunk N joined to the first of chunk N+1) → `BOUNDARY_INJECTION_PATTERN` on both chunks; matched-phrase tokens ÷ chunk tokens > `density-threshold` → `INJECTION_DENSITY`. Records the signature version.
- **`ingestion/chunking/ChunkingService`** — `chunk(CleanedDocument) → List<DocumentChunk>`. Splits the cleaned text into sentences (`java.text.BreakIterator`, `Locale.ROOT`) and paragraph breaks, packs whole sentences while the chunk's own token count stays ≤ `chunk-size-tokens`, falls back to word cuts for a sentence that alone exceeds it, and starts the next chunk at the word where the previous chunk's last ≤ `overlap-tokens` tokens begin. Assigns `chunkIndex` from 0, offsets, PDF `pageNumber`/`lastPageNumber` from the page start offsets, `tokenCount`, and the access tags. Produces nothing for empty or whitespace-only text.
- **`ingestion/chunking/TokenCounter`** — wraps jtokkit's `cl100k_base` encoding (`count(String)`).
- **`config/ChunkingProperties`** — `@ConfigurationProperties("rag.chunking")`, `@Validated` record: `chunkSizeTokens` (positive), `overlapTokens` (≥ 0), and a check that the overlap is below the chunk size; startup fails with a message naming both properties otherwise.
- **`config/IngestionProperties`** — `rag.ingestion`: `maxExtractedCharacters` (positive), `parseTimeout` (positive `Duration`), `access` (`tenantId`, `sensitivityLabel` `@NotBlank`, `allowedRoles` `@NotEmpty`).
- **`config/ScreeningProperties`** — `rag.screening`: `boundaryWindowTokens` (positive), `densityThreshold` (0–1).
- **`application.yml`** additions:
  ```yaml
  rag:
    chunking:
      chunk-size-tokens: 512
      overlap-tokens: 50
    ingestion:
      max-extracted-characters: 2000000
      parse-timeout: 60s
      access:
        tenant-id: local
        sensitivity-label: internal
        allowed-roles: [reader]
    screening:
      boundary-window-tokens: 50
      density-threshold: 0.05
  ```
- **`pom.xml`** — adds Tika's focused parser modules for PDF, Microsoft (OOXML) and HTML (versions from the Tika BOM), jtokkit, jsoup, and PDFBox/POI as direct dependencies where the hidden-text detector uses them (SPRING-11, OSS-11), versions from BOMs or properties. Every new dependency's version and license checked under the OSS conventions (OSS-01..05, OSS-16..28), including the transitive charset-detection library Tika's HTML/text handling brings in.
- **`README.md`** — a short "Ingestion" section: supported types, the chunking and screening settings, and that flagged content is quarantined once storage exists (TKT-3).

## Interfaces

RagCapstone is the only touched repo; there is no interface between repos. The Java API below is what TKT-3's `POST /api/ingest` calls; TKT-3 owns HTTP, storage, quarantine and audit.

```java
BatchProcessingResult DocumentProcessingService.process(List<DocumentSource> sources)

record DocumentSource(String name, Resource content)            // name: the original file name
record BatchProcessingResult(List<DocumentResult> documents)     // same order as the input
record DocumentResult(
    String documentName,
    DocumentStatus status,
    String message,
    UUID documentId,              // null for UNSUPPORTED_TYPE, UNREADABLE, TOO_LARGE
    String sha256,                // hex, of the original file bytes; null only if the file couldn't be read at all
    String mediaType,             // detected; null when unreadable before detection
    Integer pageCount,            // PDF only, else null
    DocumentScreening screening,  // null when not loaded
    RedactionSummary redactions,  // null when not loaded
    List<DocumentChunk> chunks)   // empty unless CHUNKED
enum DocumentStatus { CHUNKED, EMPTY, UNSUPPORTED_TYPE, UNREADABLE, TOO_LARGE }

record DocumentChunk(
    UUID documentId, String documentName, int chunkIndex, String text,
    int startOffset, int endOffset,               // [start, end) char indexes into the cleaned text
    Integer pageNumber, Integer lastPageNumber,   // PDF only, else null; 1-based
    int tokenCount,                                // cl100k_base, ≤ chunk-size-tokens
    AccessTags access, boolean flagged, List<ChunkFlag> flags)
record AccessTags(String tenantId, String sensitivityLabel, List<String> allowedRoles)
enum ChunkFlag { INJECTION_PATTERN, INJECTION_DENSITY, BOUNDARY_INJECTION_PATTERN }

record DocumentScreening(boolean flagged, List<DocumentFlag> flags, String signatureVersion)
enum DocumentFlag { INJECTION_PATTERN_IN_TEXT, INJECTION_PATTERN_IN_METADATA, HIDDEN_TEXT }
record RedactionSummary(Map<String, Integer> countsByType)   // e.g. {"EMAIL": 2, "SECRET": 1}
```

**Messages** (`DocumentResult.message`; `<name>` is the file name):
- `CHUNKED` — `Produced <N> chunks.`
- `EMPTY` — `No text could be extracted from '<name>'; no chunks were produced.`
- `UNREADABLE` — `'<name>' could not be read (it may be corrupt or encrypted) and was skipped.`
- `UNSUPPORTED_TYPE` — `'<name>' is not a PDF, DOCX, PPTX or HTML file and was skipped.`
- `TOO_LARGE` — `'<name>' has more text than the limit allows and was skipped.`

**Contract for TKT-3.** `chunks` always satisfy: consecutive `chunkIndex` from 0; `text` equals the cleaned text between the offsets; each chunk's `tokenCount ≤ chunk-size-tokens`; consecutive chunks overlap by at most `overlap-tokens` tokens. A document with `screening.flagged` or any chunk with `flagged` must be kept out of the retrievable store (RAG-13) — the quarantine rule itself is TKT-3's design. `access` is always present and must reach vector metadata (RAG-04, RAG-14).

**Configuration** — the `rag.chunking`, `rag.ingestion` and `rag.screening` keys above, all in `application.yml`; no new environment variables.

## Data flow

1. TKT-3 (or a test) passes a list of `DocumentSource`s to `DocumentProcessingService.process`.
2. For each file, in order: the loader reads the bytes, hashes them, detects the type, rejects anything not allowlisted (`UNSUPPORTED_TYPE`), and parses on the bounded pool with the timeout and character limit (`UNREADABLE`, `TOO_LARGE` on failure). It collects page segments, metadata values and hidden-text findings.
3. Each page segment is normalized, then redacted; page start offsets are recorded in the concatenated cleaned text.
4. If the cleaned text is empty or whitespace only → `EMPTY`, no chunks.
5. Screening: metadata and hidden-text results, then the full cleaned text.
6. Chunking, then per-chunk, boundary and density screening; flags are attached to the chunks and the document.
7. The `DocumentResult` is added to the batch result; one INFO line is logged. The next file continues regardless of this one's outcome.
8. Everything stays in memory and is returned to the caller; nothing is stored, embedded or sent anywhere.

**Sensitive data (DATA-02).** Uploaded documents may hold personal data and secrets. They flow: file bytes (memory only) → parsed text (memory) → redacted before chunking → chunks returned to the caller. They are never logged, stored or sent to a third party in this ticket; TKT-3 stores only redacted chunks.

## Error handling

- Each file's failure is caught at the batch boundary in `DocumentProcessingService`, mapped to its status and message, logged at WARN with the document name, status and exception class (never the exception message, which a parser may fill with document text), and the batch continues. An unexpected runtime failure in one file is logged at ERROR with the same fields and becomes `UNREADABLE`.
- Encrypted or corrupt files, parser errors and timeouts → `UNREADABLE`. Over the character limit → `TOO_LARGE`. Not allowlisted → `UNSUPPORTED_TYPE`. No text → `EMPTY`.
- Invalid chunking or screening configuration → startup fails, naming the properties.
- A timed-out parse is abandoned; its pool thread may stay busy until Tika returns, and the bounded pool and queue cap the impact.
- Logging: INFO per document (document ID, name, status, chunk count, duration); a separate security logger (`ragcapstone.security`) gets redaction counts by type (DATA-34) and screening decisions (document ID, flag types, signature version, SHA-256; PI-40). Document text, chunk text and metadata values are never logged (DATA-33, the ticket's constraint).

## Testing

### RagCapstone

JUnit 5. Fixture files are generated in the tests (PDFBox, POI, plain HTML) with obviously fake data (`example.com` addresses, `test-`/`fake-` values, DATA-37/38); no network and no Gemini call. `./mvnw verify` and `./mvnw spotless:check` must pass.

- **AC1** — one test per format (PDF, DOCX, PPTX, HTML): known text comes back from the loader through Tika; a type is detected from content even with a misleading extension.
- **AC2** — with defaults, every chunk's own `tokenCount ≤ 512` and consecutive chunks share ≤ 50 tokens starting at a word; overriding the properties (e.g. 100/10) changes the result; chunks end at sentence or paragraph breaks; a single sentence longer than the limit is cut at words; an overlap ≥ chunk size fails startup.
- **AC3** — every field is set: text equals the cleaned text between the offsets, document ID, consecutive chunk indexes, document name, access tags; for a multi-page PDF, `pageNumber`/`lastPageNumber` are correct, including a chunk spanning two pages; non-PDF chunks have null pages.
- **AC4** — a batch of good files plus a corrupt PDF, an encrypted PDF, an unsupported type and an over-limit file: the bad ones get their statuses and messages, a WARN log line names each (log capture), and the good ones are chunked.
- **AC5** — empty, whitespace-only and image-only documents → `EMPTY`, no chunks, the exact message.
- **Screening (RAG-06..11, RAG-26, PI-11)** — for each format: an injection phrase in the body, in metadata, and in hidden text (HTML comment / `display:none`, DOCX vanish, PPTX hidden slide, PDF white or invisible text) sets the right flags; a phrase split across a chunk boundary is caught by the boundary scan; a chunk over 5% density is flagged, one just under is not; homoglyph substitutions, zero-width characters and percent/base64-encoded payloads are still matched; clean documents carry no flags.
- **Redaction (DATA-13, DATA-15, DATA-23, DATA-25)** — each type is replaced with its marker; a non-Luhn 16-digit number is kept; a high-entropy key-value secret is caught; offsets and pages stay correct after redaction; counts reach the security logger without values.
- **No content in logs** — a log-capture test over a full batch asserts no document text, chunk text, metadata value or redacted value appears in any log.

## Out of scope

- Embedding, storage, the chunk/vector table, `POST /api/ingest` and any HTTP endpoint (TKT-3).
- Quarantine of flagged content and ingestion audit records (TKT-3, RAG-13 and RAG-05).
- OCR or any text inside images (RAG-09 is conditional on OCR and not added), embedded attachments, semantic chunking.
- Page or slide numbers for DOCX, PPTX and HTML.
- NER-based personal-data detection and passport/national-ID formats.
- Any change to SampleRepoAIDLC_FE.
