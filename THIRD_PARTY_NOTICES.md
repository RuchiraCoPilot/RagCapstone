# Third-party notices

Direct dependencies added for document ingestion (TKT-2). Versions come from the Tika BOM or `pom.xml` properties.

| Package | Version | License | Source |
|---|---|---|---|
| `org.apache.tika:tika-core`, `tika-parser-pdf-module`, `tika-parser-microsoft-module`, `tika-parser-html-module` | 3.3.1 | Apache-2.0 | https://central.sonatype.com/artifact/org.apache.tika/tika-core |
| `com.knuddels:jtokkit` | 1.1.0 | MIT | https://central.sonatype.com/artifact/com.knuddels/jtokkit |
| `org.jsoup:jsoup` | 1.24.1 | MIT | https://central.sonatype.com/artifact/org.jsoup/jsoup |
| `org.apache.pdfbox:pdfbox` | 3.0.7 | Apache-2.0 | https://central.sonatype.com/artifact/org.apache.pdfbox/pdfbox |
| `org.apache.poi:poi-ooxml`, `poi-ooxml-full` (tests import them) | 5.5.1 | Apache-2.0 | https://central.sonatype.com/artifact/org.apache.poi/poi-ooxml |
| `org.yaml:snakeyaml` (Spring Boot BOM version) | 2.4 | Apache-2.0 | https://central.sonatype.com/artifact/org.yaml/snakeyaml |

## Direct dependencies added for storing and embedding (TKT-3)

| Package | Version | License | Source |
|---|---|---|---|
| `org.springframework.ai:spring-ai-starter-vector-store-pgvector` | 1.1.8 | Apache-2.0 | https://central.sonatype.com/artifact/org.springframework.ai/spring-ai-starter-vector-store-pgvector |
| `com.google.genai:google-genai` | 1.37.0 | Apache-2.0 | https://central.sonatype.com/artifact/com.google.genai/google-genai |
| `com.pgvector:pgvector` (transitive, noted for the reviewer) | 0.1.6 | MIT | https://central.sonatype.com/artifact/com.pgvector/pgvector |

## Required notices by license

- **Apache-2.0** (Tika, PDFBox, POI, SnakeYAML): the license text and each project's NOTICE file are inside the jars. Redistribution keeps them.
- **MIT** (jtokkit, jsoup): the copyright notice and permission text are inside the jars. Redistribution keeps them.

## Transitive dependency used under an exception

| Package | Version | License | Source |
|---|---|---|---|
| `com.github.albfernandez:juniversalchardet` | 2.5.0 | MPL-1.1 / GPL-3.0 / LGPL-3.0 | https://github.com/albfernandez/juniversalchardet |

Brought in by the Tika Microsoft module (charset detection for Office files). Its licenses are in the prohibited class of the open-source conventions (OSS-17, OSS-23). A person approved it as an exception for TKT-2 on 2026-12-24, recorded in the design's ADR; it stays on the classpath. Listed here as OSS-28 requires.

## Version pins

Bouncy Castle (`bcprov`, `bcpkix`, `bcutil`, `bcjmail`, `-jdk18on`) is pinned to 1.87. Tika brings 1.84, which has advisories fixed in 1.85.
