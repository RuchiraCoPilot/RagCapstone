# TKT-1 Project Foundation Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build the RagCapstone Spring Boot base: Maven app, local PGVector database in Docker, Actuator health, a fail-fast `GEMINI_API_KEY` check, and a stdio MCP server exposing `check_pgvector` and `get_embedding_model_info`.

**Architecture:** One Spring Boot 3.5 application (Java 21, Spring AI 1.1) that starts in two modes from the same jar. App mode (default profile) runs web + JPA + Flyway as the `rag_app` database role with Spring AI Gemini beans configured but never called. MCP mode (`mcp` profile) runs no web server, uses plain JDBC as the `rag_readonly` role, and serves two read-only tools over stdio for Claude Code. PostgreSQL with pgvector runs in Docker Compose on 127.0.0.1 only.

**Tech Stack:** Java 21, Maven (wrapper), Spring Boot 3.5.16, Spring AI 1.1.8 (Google GenAI chat + embedding, MCP server), Spring Data JPA, Flyway 11, PostgreSQL 17 + pgvector 0.8.7, Testcontainers 1.21, MCP Java SDK 0.18.3 (test client), Spotless (google-java-format).

**Spec:** `docs/specs/TKT-1-project-foundation-design.md` (approved at commit `280cda270abb6feaf878390ce83b324e939477c8`). Ticket: `tickets/TKT-1.md`.

## Global Constraints

Every task's requirements include these. Values are copied from the ticket, the design and the ADR.

- Java 21, Maven through the committed wrapper (`./mvnw`; `mvnw.cmd` on Windows), Spring Boot 3.5.x, Spring AI 1.1.x. The ticket's Java 21 / Spring Boot 3 overrides the Spring Boot stack guide's SPRING-01 (Java 25 / Boot 4.2); every other `SPRING-*` rule applies.
- Base package `com.ragcapstone`; package by feature (`config`, `error`, `web`, `mcp`); constructor injection only; no field `@Autowired`.
- Generation model `gemini-2.5-flash` at temperature `0.1`; one embedding model `gemini-embedding-001` at `768` dimensions. Model names and temperature live in `application.yml`, never in code. The app never calls Gemini in this ticket, and only ever through Spring AI.
- API keys and passwords come from environment variables only; never committed, never logged, never in error messages (DATA-28, DATA-33, DATA-40). `application.yml` has no fallback value for `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`.
- Document and chunk content is never logged. No document or chunk table exists in this ticket (Flyway V1 enables the `vector` extension only).
- The app database role is `rag_app` (not superuser); the MCP server uses the read-only role `rag_readonly` (DATA-31).
- Actuator exposes only `health`, no details, no components; `server.address` is `127.0.0.1`; `server.server-header` is empty.
- One backend repository: only RagCapstone changes. SampleRepoAIDLC_FE is untouched.
- Dependencies: only what this ticket uses (OSS-14), every version from a BOM or a property, stable releases only. All checked on Maven Central for this plan; licenses are Apache-2.0, MIT or BSD-2-Clause (allowed by OSS-16).
- No test calls Gemini or any external service. `./mvnw verify` and `./mvnw spotless:check` must pass before a PR (SPRING-12, SPRING-13).
- Out of scope (do not add): ingestion, chunking, Apache Tika, a chunk/vector table, the PGVector vector-store module, query or retrieval logic, any web UI or login, cloud deployment, chunk size / overlap / top-k / similarity-threshold settings.

Prerequisites on the machine that runs this plan: JDK 21, Docker (Testcontainers and Docker Compose), and `curl`. Commands below use `./mvnw`; on Windows use Git Bash or `.\mvnw.cmd`.

## Review Focus

Inputs and conditions the design implies that no acceptance criterion names directly. Each has a test in the task that owns the code.

1. `DB_URL` (or another required database variable) unset in app mode: the app must fail naming the variable, not start with a default. Test: Task 3, `StartupFailureIT.missingDbUrlNamesTheVariable`.
2. `GEMINI_API_KEY` set but only whitespace: same failure as unset. Test: Task 3, `MissingGeminiKeyFailureAnalyzerTest.whitespaceKeyIsReportedByName`.
3. Database unreachable at app start: a clean non-zero exit with a connection error, and neither the database password nor the Gemini key appears in the output. Test: Task 3, `StartupFailureIT.unreachableDatabaseFailsWithoutLeakingSecrets`.
4. MCP `check_pgvector` against a reachable database that has no `vector` extension, and against wrong credentials: structured result, never an exception, never credentials in the output. Tests: Task 5, `PgvectorStatusToolTest.databaseWithoutPgvector` and `wrongPasswordReportsAuthenticationFailure`.
5. Other Actuator endpoints (`/actuator/env`, `/actuator/beans`) must not be reachable: they return the org 404 envelope. Test: Task 4, `BaseWiringTest.otherActuatorEndpointsAreNotExposed`.

## Repo map

| Order | Repo | Tasks | What changes |
|---|---|---|---|
| 1 | RagCapstone | 1–6 | New Spring Boot app at the repo root: build, local PGVector + roles + Flyway V1, config and fail-fast Gemini key check, Actuator health and base web wiring, `mcp` profile with the two MCP tools and `.mcp.json`, README |

## Repo 1: RagCapstone

All paths are relative to the RagCapstone repo root. Work on the ticket branch. Java files are formatted with `./mvnw spotless:apply` before each commit.

File map (created by the tasks below):

```
pom.xml, mvnw, mvnw.cmd, .mvn/wrapper/maven-wrapper.properties, .gitignore, .gitattributes   Task 1
docker-compose.yml, docker/init/01-roles.sh, .env.example                                      Task 2
src/main/resources/db/migration/V1__enable_pgvector.sql, db/undo/U1__enable_pgvector.sql       Task 2
src/main/java/com/ragcapstone/Application.java                                                 Task 1
src/main/java/com/ragcapstone/config/{GeminiProperties,GeminiKeyConfig,
    MissingGeminiKeyFailureAnalyzer,EmbeddingModelProperties,ModelConfig}.java                  Task 3
src/main/resources/application.yml, META-INF/spring.factories                                  Task 3 (+ Task 4 adds keys)
src/main/java/com/ragcapstone/web/RequestIdFilter.java                                         Task 4
src/main/java/com/ragcapstone/error/{AppError,ValidationError,NotFoundError,
    ErrorResponse,GlobalExceptionHandler}.java                                                  Task 4
src/main/java/com/ragcapstone/mcp/{PgvectorStatus,PgvectorStatusTool,EmbeddingModelInfo,
    EmbeddingModelInfoTool,McpToolsConfig}.java, src/main/resources/application-mcp.yml, .mcp.json   Task 5
README.md                                                                                      Task 6
src/test/java/com/ragcapstone/...                                                              with each task
```

### Task 1 [RagCapstone]: Maven build skeleton

**Files:**
- Create: `pom.xml`, `mvnw`, `mvnw.cmd`, `.mvn/wrapper/maven-wrapper.properties`
- Create: `src/main/java/com/ragcapstone/Application.java`
- Create: `.gitignore`, `.gitattributes`

**Interfaces:**
- Produces: a compiling project whose jar is `target/ragcapstone.jar` (executable, Spring Boot repackaged); the dependency set every later task uses; `./mvnw spotless:check` wired into `verify`; failsafe running `*IT` classes after `package`.

- [ ] **Step 1: Add the Maven wrapper**

If `mvn` is installed: `mvn -B -N org.apache.maven.plugins:maven-wrapper-plugin:3.3.4:wrapper -Dmaven=3.9.16`. If it is not, download any Maven project skeleton from `https://start.spring.io/starter.zip` (`-d type=maven-project -d javaVersion=21`) and copy only `mvnw`, `mvnw.cmd` and `.mvn/` from it, then set `distributionUrl` in `.mvn/wrapper/maven-wrapper.properties` to Apache Maven 3.9.16 (`https://repo.maven.apache.org/maven2/org/apache/maven/apache-maven/3.9.16/apache-maven-3.9.16-bin.zip`). Check `./mvnw -v` prints Maven 3.9.16 and Java 21.

- [ ] **Step 2: Write `pom.xml`**

```xml
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
  <modelVersion>4.0.0</modelVersion>

  <parent>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-parent</artifactId>
    <version>3.5.16</version>
    <relativePath/>
  </parent>

  <groupId>com.ragcapstone</groupId>
  <artifactId>ragcapstone</artifactId>
  <version>0.1.0-SNAPSHOT</version>
  <name>ragcapstone</name>

  <properties>
    <java.version>21</java.version>
    <spring-ai.version>1.1.8</spring-ai.version>
    <!-- Overrides of the Spring Boot BOM, to the newest release in the same major line (OSS-04) -->
    <flyway.version>11.20.3</flyway.version>
    <postgresql.version>42.7.15</postgresql.version>
    <!-- Must match the MCP SDK version spring-ai-mcp 1.1.8 depends on -->
    <mcp-sdk.version>0.18.3</mcp-sdk.version>
    <spotless.version>3.12.0</spotless.version>
    <google-java-format.version>2.0.0</google-java-format.version>
  </properties>

  <dependencyManagement>
    <dependencies>
      <dependency>
        <groupId>org.springframework.ai</groupId>
        <artifactId>spring-ai-bom</artifactId>
        <version>${spring-ai.version}</version>
        <type>pom</type>
        <scope>import</scope>
      </dependency>
    </dependencies>
  </dependencyManagement>

  <dependencies>
    <dependency><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-web</artifactId></dependency>
    <dependency><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-actuator</artifactId></dependency>
    <dependency><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-data-jpa</artifactId></dependency>
    <dependency><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-validation</artifactId></dependency>
    <dependency><groupId>org.postgresql</groupId><artifactId>postgresql</artifactId><scope>runtime</scope></dependency>
    <dependency><groupId>org.flywaydb</groupId><artifactId>flyway-core</artifactId></dependency>
    <dependency><groupId>org.flywaydb</groupId><artifactId>flyway-database-postgresql</artifactId><scope>runtime</scope></dependency>
    <dependency><groupId>org.springframework.ai</groupId><artifactId>spring-ai-starter-model-google-genai</artifactId></dependency>
    <dependency><groupId>org.springframework.ai</groupId><artifactId>spring-ai-starter-model-google-genai-embedding</artifactId></dependency>
    <dependency><groupId>org.springframework.ai</groupId><artifactId>spring-ai-starter-mcp-server</artifactId></dependency>

    <!-- Imported directly by the end-to-end MCP test only. Already a compile dependency of
         spring-ai-mcp; declared here (default scope, so it is not downgraded) because the test imports it (OSS-11). -->
    <dependency><groupId>io.modelcontextprotocol.sdk</groupId><artifactId>mcp</artifactId><version>${mcp-sdk.version}</version></dependency>

    <dependency><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-test</artifactId><scope>test</scope></dependency>
    <dependency><groupId>org.testcontainers</groupId><artifactId>testcontainers</artifactId><scope>test</scope></dependency>
    <dependency><groupId>org.testcontainers</groupId><artifactId>postgresql</artifactId><scope>test</scope></dependency>
  </dependencies>

  <build>
    <finalName>ragcapstone</finalName>
    <plugins>
      <plugin>
        <groupId>org.springframework.boot</groupId>
        <artifactId>spring-boot-maven-plugin</artifactId>
      </plugin>
      <!-- Runs *IT classes after the jar is built; the parent configures its goals -->
      <plugin>
        <groupId>org.apache.maven.plugins</groupId>
        <artifactId>maven-failsafe-plugin</artifactId>
      </plugin>
      <plugin>
        <groupId>com.diffplug.spotless</groupId>
        <artifactId>spotless-maven-plugin</artifactId>
        <version>${spotless.version}</version>
        <configuration>
          <java>
            <googleJavaFormat><version>${google-java-format.version}</version></googleJavaFormat>
          </java>
        </configuration>
        <executions>
          <execution><phase>verify</phase><goals><goal>check</goal></goals></execution>
        </executions>
      </plugin>
    </plugins>
  </build>
</project>
```

Two departures from the design's dependency list, both under OSS-14 (only what the ticket uses): `spring-boot-testcontainers` is not added (containers are wired with `@DynamicPropertySource`, not `@ServiceConnection`), and Testcontainers' `junit-jupiter` module is not added (the shared container is started by a static holder, Task 2). If `spotless:apply` fails because google-java-format 2.0.0 does not run on this JDK/plugin combination, use `1.37.0` and say so in the commit message.

- [ ] **Step 3: Write `Application.java`**

`com.ragcapstone.Application`: `@SpringBootApplication public class Application` with `public static void main(String[] args)` calling `SpringApplication.run(Application.class, args)`.

- [ ] **Step 4: Write `.gitignore` and `.gitattributes`**

`.gitignore` lists, one per line: `target/`, `logs/`, `.env`, `.env.*` followed by `!.env.example`, `*.pem`, `*.key`, `*.p12`, `*.jks`, `*.crt`, `.idea/`, `*.iml`, `.vscode/`, `.DS_Store`. (`.env` and variants, key and certificate files: DATA-40; `target/` is build output; `logs/` holds the MCP log file from Task 5.)

`.gitattributes` (shell scripts must keep LF line endings or the container init script breaks on Windows checkouts):

```
* text=auto
*.sh text eol=lf
mvnw text eol=lf
*.cmd text eol=crlf
```

- [ ] **Step 5: Verify it builds**

Run: `./mvnw -B spotless:apply compile`
Expected: `BUILD SUCCESS` (first run downloads dependencies). Then `./mvnw -B spotless:check` also `BUILD SUCCESS`.

- [ ] **Step 6: Commit**

```bash
git add pom.xml mvnw mvnw.cmd .mvn .gitignore .gitattributes src/main/java/com/ragcapstone/Application.java
git commit -m "feat(build): add Spring Boot 3.5 Maven skeleton with Spotless and failsafe"
```

### Task 2 [RagCapstone]: Local PGVector database, roles and Flyway V1

**Files:**
- Create: `docker-compose.yml`, `docker/init/01-roles.sh`, `.env.example`
- Create: `src/main/resources/db/migration/V1__enable_pgvector.sql`, `src/main/resources/db/undo/U1__enable_pgvector.sql`
- Create: `src/test/java/com/ragcapstone/support/PgvectorTestDatabase.java`
- Test: `src/test/java/com/ragcapstone/DatabaseInitTest.java`

**Interfaces:**
- Produces (test support, used by Tasks 3–5): `PgvectorTestDatabase` with
  - `static PgvectorTestDatabase shared()` (one container per JVM, started on first use) and `static PgvectorTestDatabase startNew()` (a fresh container the caller may stop);
  - `String jdbcUrl(String database)` (host and mapped port of the container, e.g. `jdbc:postgresql://localhost:32768/rag`); `void stop()`;
  - constants `APP_USER = "rag_app"`, `APP_PASSWORD = "test-app-password"`, `READONLY_USER = "rag_readonly"`, `READONLY_PASSWORD = "test-readonly-password"`, `SUPERUSER = "test"`, `SUPERUSER_PASSWORD = "test-superuser-password"`.
- The container runs the real `docker/init/01-roles.sh` and the image tag from `docker-compose.yml`, so the tests exercise what developers run.
- Produces (runtime): database `rag` with roles `rag_app` and `rag_readonly` and the `vector` extension; Flyway V1.

- [ ] **Step 1: Write the failing test `DatabaseInitTest`**

Uses `PgvectorTestDatabase.shared()` and plain JDBC (`DriverManager`) plus Flyway's Java API. Tests (names and assertions):

```java
@Test void appRoleIsNotSuperuserAndOwnsPublicSchema()
  // as SUPERUSER on database "rag":
  //   SELECT rolsuper, rolcanlogin FROM pg_roles WHERE rolname = 'rag_app'        -> false, true
  //   SELECT pg_get_userbyid(nspowner) FROM pg_namespace WHERE nspname = 'public'  -> "rag_app"

@Test void readonlyRoleHasStatsAccessButCannotWrite()
  // SELECT pg_has_role('rag_readonly', 'pg_read_all_stats', 'member')              -> true
  // connected as rag_readonly to "rag": CREATE TABLE t (id int)                     -> SQLException, SQLState "42501"

@Test void vectorExtensionExistsInRagDatabase()
  // connected as rag_app to "rag": SELECT extname FROM pg_extension                 -> contains "vector"

@Test void flywayV1AppliesAsAppRoleAndReadonlyCanSelectTheHistory()
  // Flyway.configure().dataSource(jdbcUrl("rag"), APP_USER, APP_PASSWORD).load().migrate()
  // then SELECT version, success FROM flyway_schema_history WHERE version = '1'     -> one row, success = true
  // as rag_readonly: SELECT count(*) FROM flyway_schema_history                     -> succeeds
  // as rag_readonly: DELETE FROM flyway_schema_history                              -> SQLException, SQLState "42501"
```

- [ ] **Step 2: Run the test to verify it fails**

Run: `./mvnw -B test -Dtest=DatabaseInitTest`
Expected: FAIL (compilation error: `PgvectorTestDatabase` does not exist).

- [ ] **Step 3: Write the Docker, script and migration files**

`docker-compose.yml`: one service `postgres`, image `pgvector/pgvector:0.8.7-pg17` (exact tag, checked on Docker Hub), `ports: ["127.0.0.1:5432:5432"]`, `environment` `POSTGRES_PASSWORD`, `RAG_APP_PASSWORD`, `RAG_READONLY_PASSWORD` each written `${NAME:?set NAME in .env}` so Compose refuses to start with a missing value, volumes `pgdata:/var/lib/postgresql/data` and `./docker/init:/docker-entrypoint-initdb.d:ro`, `healthcheck` `["CMD-SHELL", "pg_isready -U postgres"]` (interval 5s, timeout 5s, retries 10), named volume `pgdata`. The `image:` line is read by the tests; keep it on one line in the form `image: pgvector/pgvector:<tag>`.

`docker/init/01-roles.sh` (runs once, on first start of an empty volume, as the container superuser; no password is written in it):

```bash
#!/bin/bash
set -euo pipefail

: "${RAG_APP_PASSWORD:?RAG_APP_PASSWORD must be set}"
: "${RAG_READONLY_PASSWORD:?RAG_READONLY_PASSWORD must be set}"

psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres \
  -v app_password="$RAG_APP_PASSWORD" -v readonly_password="$RAG_READONLY_PASSWORD" <<'SQL'
CREATE ROLE rag_app LOGIN PASSWORD :'app_password' NOSUPERUSER NOCREATEDB NOCREATEROLE;
CREATE ROLE rag_readonly LOGIN PASSWORD :'readonly_password' NOSUPERUSER NOCREATEDB NOCREATEROLE;
GRANT pg_read_all_stats TO rag_readonly;
CREATE DATABASE rag OWNER rag_app;
REVOKE ALL ON DATABASE rag FROM PUBLIC;
GRANT CONNECT ON DATABASE rag TO rag_readonly;
\connect rag
CREATE EXTENSION IF NOT EXISTS vector;
ALTER SCHEMA public OWNER TO rag_app;
GRANT USAGE ON SCHEMA public TO rag_readonly;
ALTER DEFAULT PRIVILEGES FOR ROLE rag_app IN SCHEMA public GRANT SELECT ON TABLES TO rag_readonly;
SQL
```

`src/main/resources/db/migration/V1__enable_pgvector.sql`: `CREATE EXTENSION IF NOT EXISTS vector;` (a no-op when the init script already created it; `rag_app` is not a superuser, so the init script is what really creates it). `src/main/resources/db/undo/U1__enable_pgvector.sql`: `DROP EXTENSION IF EXISTS vector;`, kept outside `db/migration` so Flyway never runs it (the database conventions require a reversal alongside each migration).

`.env.example`, every variable with a placeholder and a one-line comment above each group: `POSTGRES_PASSWORD=change-me-superuser`, `RAG_APP_PASSWORD=change-me-app`, `RAG_READONLY_PASSWORD=change-me-readonly`, `DB_URL=jdbc:postgresql://127.0.0.1:5432/rag`, `DB_USERNAME=rag_app`, `DB_PASSWORD=change-me-app`, `MCP_DB_USERNAME=rag_readonly`, `MCP_DB_PASSWORD=change-me-readonly`, `GEMINI_API_KEY=your-gemini-api-key`. A comment states that `DB_PASSWORD` must equal `RAG_APP_PASSWORD` and `MCP_DB_PASSWORD` must equal `RAG_READONLY_PASSWORD`, and that Spring Boot does not read this file: export the variables (README, Task 6).

- [ ] **Step 4: Write `PgvectorTestDatabase`**

Wraps `PostgreSQLContainer<?>`. Image: read `docker-compose.yml` (relative path; surefire runs in the project directory), match `image:\s*(pgvector/pgvector:\S+)`, wrap in `DockerImageName.parse(...).asCompatibleSubstituteFor("postgres")`. Configure `.withUsername("test").withPassword("test-superuser-password")`, `.withEnv("RAG_APP_PASSWORD", APP_PASSWORD)`, `.withEnv("RAG_READONLY_PASSWORD", READONLY_PASSWORD)`, and `.withCopyFileToContainer(MountableFile.forHostPath("docker/init/01-roles.sh", 0755), "/docker-entrypoint-initdb.d/01-roles.sh")`. `shared()` returns a static instance created lazily and never stopped explicitly (Testcontainers' reaper removes it when the JVM exits). `jdbcUrl(db)` = `"jdbc:postgresql://" + container.getHost() + ":" + container.getMappedPort(5432) + "/" + db`.

- [ ] **Step 5: Run the test to verify it passes**

Run: `./mvnw -B test -Dtest=DatabaseInitTest`
Expected: PASS (4 tests). Also run `docker compose --env-file .env.example config` and expect valid YAML output with the image and the `127.0.0.1:5432` mapping.

- [ ] **Step 6: Commit**

```bash
git add docker-compose.yml docker .env.example src/main/resources/db src/test/java/com/ragcapstone
git commit -m "feat(db): add pgvector Docker Compose, role init script and Flyway V1"
```

### Task 3 [RagCapstone]: Application config and fail-fast Gemini key check

**Files:**
- Create: `src/main/resources/application.yml`, `src/main/resources/META-INF/spring.factories`
- Create: `src/main/java/com/ragcapstone/config/GeminiProperties.java`, `GeminiKeyConfig.java`, `MissingGeminiKeyFailureAnalyzer.java`, `EmbeddingModelProperties.java`, `ModelConfig.java`
- Test: `src/test/java/com/ragcapstone/config/ApplicationYmlTest.java`, `MissingGeminiKeyFailureAnalyzerTest.java`
- Test: `src/test/java/com/ragcapstone/support/JarProcess.java` (helper), `src/test/java/com/ragcapstone/StartupFailureIT.java`

**Interfaces:**
- Consumes: `PgvectorTestDatabase` (Task 2).
- Produces: `application.yml` keys used by Tasks 4–5 (`spring.ai.google.genai.embedding.text.options.{model,dimensions}`); record `EmbeddingModelProperties(@NotBlank String model, @Positive int dimensions)` bound from `spring.ai.google.genai.embedding.text.options` (active in every profile, via `ModelConfig`); record `GeminiProperties(@NotBlank String apiKey)` bound from `spring.ai.google.genai`, active only outside the `mcp` profile (via `GeminiKeyConfig`, `@Profile("!mcp")`); `MissingGeminiKeyFailureAnalyzer` (public, registered in `META-INF/spring.factories`); test helper `JarProcess.run(Map<String,String> env, String... args)` returning `Result(int exitCode, String output)`: runs `target/ragcapstone.jar` with the JVM running the test (`java.home`), removes `GEMINI_API_KEY` from the inherited environment before applying `env`, merges stderr into stdout, kills the process and fails the test after 90 seconds.

- [ ] **Step 1: Write the failing tests**

`ApplicationYmlTest` (no Spring context; loads the file with `YamlPropertySourceLoader` from the classpath and reads the raw text):

```java
@Test void modelSettingsComeFromYaml()
  // gemini-2.5-flash, temperature 0.1, gemini-embedding-001, dimensions 768 under
  // spring.ai.google.genai.chat.options.model / .temperature and
  // spring.ai.google.genai.embedding.text.options.model / .dimensions

@Test void databaseSettingsHaveNoFallbackValues()
  // raw text contains ${DB_URL}, ${DB_USERNAME}, ${DB_PASSWORD} exactly (no ":" default),
  // and the only "${GEMINI_API_KEY:}" defaults are the two api-key lines

@Test void hardeningSettingsArePresent()
  // jpa ddl-auto "validate", jackson fail-on-unknown-properties true
  // (server.address and server.server-header settings are asserted in Task 4 once they exist)
```

`MissingGeminiKeyFailureAnalyzerTest` (two tests, `blankKeyIsReportedByName` with value `""` and `whitespaceKeyIsReportedByName` with value `"   "`, sharing one helper). It starts the real application with `new SpringApplicationBuilder(Application.class).web(WebApplicationType.NONE).run(args)` using arguments `--spring.ai.google.genai.api-key=<value>`, `--spring.ai.google.genai.embedding.api-key=x`, `--spring.datasource.url=jdbc:postgresql://127.0.0.1:1/rag`, `--spring.datasource.username=u`, `--spring.datasource.password=p`, `--spring.main.banner-mode=off`; catches the exception with `catchThrowable`; and runs `new MissingGeminiKeyFailureAnalyzer().analyze(failure)`:

```java
assertThat(analysis).isNotNull();
assertThat(analysis.getDescription()).isEqualTo("GEMINI_API_KEY environment variable is not set.");
assertThat(analysis.getAction()).isEqualTo("Set GEMINI_API_KEY before starting the application.");
```

`StartupFailureIT` (failsafe, runs against the built jar via `JarProcess`; the base environment for each case is `DB_URL` = `shared().jdbcUrl("rag")`, `DB_USERNAME=rag_app`, `DB_PASSWORD=<APP_PASSWORD>`):

```java
@Test void absentKeyFailsNamingTheVariable()      // no GEMINI_API_KEY at all
@Test void blankKeyFailsNamingTheVariable()       // GEMINI_API_KEY=""
  // both: exitCode != 0; output contains "GEMINI_API_KEY environment variable is not set."
  // and "Set GEMINI_API_KEY before starting the application."
@Test void missingDbUrlNamesTheVariable()         // GEMINI_API_KEY="fake-gemini-key-value", DB_URL not set
  // exitCode != 0; output contains "DB_URL"
@Test void unreachableDatabaseFailsWithoutLeakingSecrets()
  // GEMINI_API_KEY="fake-gemini-key-value", DB_URL=jdbc:postgresql://127.0.0.1:1/rag,
  // DB_PASSWORD="super-secret-test-password"
  // exitCode != 0; output contains neither "super-secret-test-password" nor "fake-gemini-key-value"
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `./mvnw -B test -Dtest='ApplicationYmlTest,MissingGeminiKeyFailureAnalyzerTest'`
Expected: FAIL (no `application.yml`; analyzer class does not exist).

- [ ] **Step 3: Implement the configuration**

`src/main/resources/application.yml` (the first document applies to every profile):

```yaml
spring:
  application:
    name: ragcapstone
  datasource:
    url: ${DB_URL}
    username: ${DB_USERNAME}
    password: ${DB_PASSWORD}
  jpa:
    hibernate:
      ddl-auto: validate
    open-in-view: false
  jackson:
    deserialization:
      fail-on-unknown-properties: true
  ai:
    mcp:
      server:
        enabled: false          # switched on by the mcp profile only
    google:
      genai:
        api-key: ${GEMINI_API_KEY:}
        chat:
          options:
            model: gemini-2.5-flash
            temperature: 0.1
        embedding:
          api-key: ${GEMINI_API_KEY:}
          text:
            options:
              model: gemini-embedding-001
              dimensions: 768
```

The property names above were confirmed against the Spring AI 1.1.8 `spring-configuration-metadata.json` (`spring.ai.google.genai.api-key`, `.chat.options.model|temperature`, `.embedding.api-key`, `.embedding.text.options.model|dimensions`).

`GeminiProperties`: `@ConfigurationProperties(prefix = "spring.ai.google.genai") @Validated public record GeminiProperties(@NotBlank String apiKey) {}`. It binds the same key Spring AI reads; unknown sibling keys are ignored. `GeminiKeyConfig`: `@Configuration(proxyBeanMethods = false) @Profile("!mcp") @EnableConfigurationProperties(GeminiProperties.class)`. Because it is a scanned application configuration, its bean is registered, and therefore created, before Spring AI's auto-configured beans, so the blank key fails here first. `EmbeddingModelProperties`: `@ConfigurationProperties("spring.ai.google.genai.embedding.text.options") @Validated public record EmbeddingModelProperties(@NotBlank String model, @Positive int dimensions) {}`; `ModelConfig`: `@Configuration(proxyBeanMethods = false) @EnableConfigurationProperties(EmbeddingModelProperties.class)`.

`MissingGeminiKeyFailureAnalyzer`: `public class MissingGeminiKeyFailureAnalyzer extends AbstractFailureAnalyzer<BindValidationException>`; in `analyze(Throwable rootFailure, BindValidationException cause)` return `null` unless `cause.getValidationErrors().getName().toString()` equals `"spring.ai.google.genai"` (the only validated field there is the key), otherwise `new FailureAnalysis("GEMINI_API_KEY environment variable is not set.", "Set GEMINI_API_KEY before starting the application.", cause)`. Never include any property value. `META-INF/spring.factories`: `org.springframework.boot.diagnostics.FailureAnalyzer=com.ragcapstone.config.MissingGeminiKeyFailureAnalyzer`.

If `MissingGeminiKeyFailureAnalyzerTest` shows Spring AI's own api-key error winning over the validation failure, fix it in `GeminiKeyConfig`, not in the test: add a static `@Bean BeanFactoryPostProcessor` there that binds `GeminiProperties` from the `Environment` with a `ValidationBindHandler` (`Binder.get(env).bind("spring.ai.google.genai", Bindable.of(GeminiProperties.class), handler)`), so the same `BindValidationException` is raised before any other bean is created. The analyzer stays as written.

- [ ] **Step 4: Write `JarProcess` and run the unit tests**

Run: `./mvnw -B test -Dtest='ApplicationYmlTest,MissingGeminiKeyFailureAnalyzerTest'`
Expected: PASS (3 + 2 tests).

- [ ] **Step 5: Run the integration test against the real jar**

Run: `./mvnw -B verify -Dtest=NoSuchTest -Dsurefire.failIfNoSpecifiedTests=false -Dit.test=StartupFailureIT -Dspotless.check.skip=true`
Expected: PASS (4 tests). The jar is built first by the `package` phase.

- [ ] **Step 6: Commit**

```bash
git add src/main/resources src/main/java/com/ragcapstone/config src/test/java
git commit -m "feat(config): add application.yml and fail-fast GEMINI_API_KEY check"
```

### Task 4 [RagCapstone]: Actuator health and base web wiring

**Files:**
- Modify: `src/main/resources/application.yml` (add the `server`, `management` and logging keys below)
- Create: `src/main/java/com/ragcapstone/web/RequestIdFilter.java`
- Create: `src/main/java/com/ragcapstone/error/AppError.java`, `ValidationError.java`, `NotFoundError.java`, `ErrorResponse.java`, `GlobalExceptionHandler.java`
- Create: `src/test/java/com/ragcapstone/support/AppModeIntegrationTest.java`
- Test: `src/test/java/com/ragcapstone/ActuatorHealthTest.java`, `ActuatorHealthDownTest.java`, `BaseWiringTest.java`

**Interfaces:**
- Consumes: `PgvectorTestDatabase` (Task 2), `application.yml` (Task 3).
- Produces: `RequestIdFilter.MDC_KEY = "requestId"` and `RequestIdFilter.HEADER = "X-Request-Id"` (public constants); the org error envelope as records `ErrorResponse(ErrorBody error, Meta meta)`, `ErrorBody(String code, String message, List<FieldIssue> details)`, `FieldIssue(String field, String issue)`, `Meta(String requestId)`; error types `AppError` (abstract, `RuntimeException`; `HttpStatus status()`, `String code()`), `ValidationError(String message)` (400, `VALIDATION_ERROR`), `NotFoundError(String message)` (404, `NOT_FOUND`).
- Test support: abstract `AppModeIntegrationTest` — `@SpringBootTest(webEnvironment = RANDOM_PORT, properties = {"spring.ai.google.genai.api-key=test-key", "spring.ai.google.genai.embedding.api-key=test-key"})` plus a `@DynamicPropertySource` that points `spring.datasource.url|username|password` at `PgvectorTestDatabase.shared()` (database `rag`, user `rag_app`); exposes an injected `TestRestTemplate`.

- [ ] **Step 1: Write the failing tests**

`ActuatorHealthTest extends AppModeIntegrationTest` (AC1):

```java
@Test void healthIsUpWithExactlyStatus()
  // context started => Flyway history has version 1 and pg_extension contains "vector"
  // (JdbcTemplate or DataSource injected);
  // GET /actuator/health => 200 and the JSON tree equals {"status":"UP"} (no components, no details)
```

`ActuatorHealthDownTest` (own container so stopping it does not break other tests): `@SpringBootTest(RANDOM_PORT)` with the same fake-key properties, `spring.datasource.hikari.connection-timeout=2000`, and a `@DynamicPropertySource` backed by `PgvectorTestDatabase.startNew()` held in a static field.

```java
@Test void healthIsDownWith503WhenDatabaseStops()
  // first GET /actuator/health => 200; stop the container; then await (Awaitility, at most 20 s)
  // GET /actuator/health => 503 and the JSON tree equals {"status":"DOWN"}
```

`BaseWiringTest extends AppModeIntegrationTest`, importing a nested test-only controller with `@Import(BaseWiringTest.EchoController.class)` (a static nested `@RestController` mapped `POST /test/echo` taking `@Valid @RequestBody Echo(@NotBlank String name)`, `POST /test/boom` throwing `IllegalStateException("secret-internal-detail")`, `POST /test/not-found` throwing `new NotFoundError("no such thing")`):

```java
@Test void unknownRouteReturnsEnvelopeWithRequestId()
  // GET /no-such-route => 404; header X-Request-Id non-blank; error.code "NOT_FOUND";
  // meta.requestId equals the header; response has no "Server" header;
  // body contains none of "trace", "stackTrace", "exception"
@Test void wrongMethodReturns405Envelope()           // GET /test/echo => 405, error.code "METHOD_NOT_ALLOWED"
@Test void malformedJsonReturns400Envelope()         // POST /test/echo body {"name": => 400, error.code "MALFORMED_REQUEST"
@Test void unknownJsonPropertyReturns400()           // {"name":"x","extra":1} => 400, error.code "MALFORMED_REQUEST"
@Test void invalidBodyReturnsFieldDetails()          // {"name":""} => 400, "VALIDATION_ERROR", details[0].field "name"
@Test void appErrorUsesItsStatusAndCode()            // POST /test/not-found => 404, "NOT_FOUND", message "no such thing"
@Test void unexpectedErrorReturns500WithoutDetail()  // POST /test/boom => 500, "INTERNAL_ERROR",
                                                     // message "An unexpected error occurred.", body lacks "secret-internal-detail"
@Test void otherActuatorEndpointsAreNotExposed()     // GET /actuator/env and /actuator/beans => 404 envelope
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `./mvnw -B test -Dtest='ActuatorHealthTest,BaseWiringTest'`
Expected: FAIL (health shows details or components; no envelope, no request id, `Server` header present).

- [ ] **Step 3: Add the configuration keys**

Append to the first document of `application.yml`:

```yaml
server:
  address: 127.0.0.1
  server-header: ""
  error:
    include-stacktrace: never
    whitelabel:
      enabled: false
management:
  endpoints:
    web:
      exposure:
        include: health
  endpoint:
    health:
      show-details: never
      show-components: never
```

and a second document (structured JSON logs everywhere except MCP mode, whose console is off):

```yaml
---
spring:
  config:
    activate:
      on-profile: "!mcp"
logging:
  structured:
    format:
      console: ecs
```

- [ ] **Step 4: Implement the web and error code**

`RequestIdFilter extends OncePerRequestFilter`: `@Component @ConditionalOnWebApplication @Order(Ordered.HIGHEST_PRECEDENCE)`. For every request generate a new `UUID` (never trust a client-supplied value), put it in `MDC` under `MDC_KEY`, set it as the `X-Request-Id` response header before the chain runs, and remove it from the MDC in `finally`.

`AppError`, `ValidationError`, `NotFoundError` and the records as described under Interfaces. `GlobalExceptionHandler`: `@RestControllerAdvice @ConditionalOnWebApplication`, `extends ResponseEntityExceptionHandler`. Behaviour (SPRING-06, error-handling conventions):
- override `handleExceptionInternal(Exception, Object, HttpHeaders, HttpStatusCode, WebRequest)` to always return an `ErrorResponse` with `meta.requestId` from the MDC: 404 → `NOT_FOUND`, 405 → `METHOD_NOT_ALLOWED`, `HttpMessageNotReadableException` → 400 `MALFORMED_REQUEST` with a fixed message (never the Jackson text), any other 4xx → the status name, with a fixed generic message;
- override `handleMethodArgumentNotValid` → 400 `VALIDATION_ERROR` with one `FieldIssue` per field error (field name and the constraint message);
- `@ExceptionHandler(AppError.class)` → the error's own status and code and message;
- `@ExceptionHandler(Exception.class)` → 500 `INTERNAL_ERROR`, message `"An unexpected error occurred."`;
- log 4xx at WARN and 5xx at ERROR with the exception as cause (the stack trace goes to the log only); never log request bodies or headers.

- [ ] **Step 5: Run the tests to verify they pass**

Run: `./mvnw -B test -Dtest='ActuatorHealthTest,ActuatorHealthDownTest,BaseWiringTest'`
Expected: PASS (1 + 1 + 8 tests). Also run `./mvnw -B test` and expect every test from Tasks 2–4 green.

- [ ] **Step 6: Commit**

```bash
git add src/main src/test
git commit -m "feat(web): add health-only Actuator, request ID filter and org error envelope"
```

### Task 5 [RagCapstone]: MCP server with check_pgvector and get_embedding_model_info

**Files:**
- Create: `src/main/resources/application-mcp.yml`, `.mcp.json`
- Create: `src/main/java/com/ragcapstone/mcp/PgvectorStatus.java`, `PgvectorStatusTool.java`, `EmbeddingModelInfo.java`, `EmbeddingModelInfoTool.java`, `McpToolsConfig.java`
- Test: `src/test/java/com/ragcapstone/mcp/PgvectorStatusToolTest.java`, `EmbeddingModelInfoToolTest.java`, `McpConfigFileTest.java`, `McpServerIT.java`

**Interfaces:**
- Consumes: `EmbeddingModelProperties` (Task 3), `PgvectorTestDatabase` (Task 2), `JarProcess`-style jar launching (Task 3).
- Produces: `record PgvectorStatus(boolean databaseReachable, String postgresVersion, boolean pgvectorInstalled, String pgvectorVersion, List<TableStat> tables, String error)` with nested `record TableStat(String name, long estimatedRowCount, long totalSizeBytes)` and `static PgvectorStatus unreachable(String error)`; `record EmbeddingModelInfo(String provider, String model, int dimensions)`; `@Component @Profile("mcp") PgvectorStatusTool(JdbcTemplate)` with `@Tool(name = "check_pgvector") PgvectorStatus checkPgvector()`; `@Component @Profile("mcp") EmbeddingModelInfoTool(EmbeddingModelProperties)` with `@Tool(name = "get_embedding_model_info") EmbeddingModelInfo getEmbeddingModelInfo()`; MCP server name `rag-debug` over stdio.
- JSON field names are exactly those in the design's Interfaces section.

- [ ] **Step 1: Write the failing tests**

`PgvectorStatusToolTest` builds the tool with a helper `toolFor(url, user, password)` that creates a `HikariDataSource` (`setConnectionTimeout(3000)`, `setInitializationFailTimeout(-1)`) wrapped in a `JdbcTemplate`, and closes the pool after each test. Before the reachable test, run Flyway as `rag_app` so `flyway_schema_history` exists.

```java
@Test void reportsStatusAndTableStatsAsReadonlyRole()
  // rag_readonly on database "rag": databaseReachable true; postgresVersion startsWith "PostgreSQL 17";
  // pgvectorInstalled true; pgvectorVersion matches \d+\.\d+(\.\d+)?; error null;
  // tables contains name "flyway_schema_history" with estimatedRowCount >= 0 and totalSizeBytes >= 0

@Test void databaseWithoutPgvector()
  // rag_readonly on database "postgres" (no vector extension there): databaseReachable true,
  // pgvectorInstalled false, pgvectorVersion null, error null

@Test void unreachableDatabaseReturnsDataWithinTimeout()
  // jdbc:postgresql://127.0.0.1:1/rag: assertTimeoutPreemptively(10 s) { result = checkPgvector() }
  // databaseReachable false, postgresVersion null, pgvectorInstalled false, pgvectorVersion null,
  // tables empty, error "connection refused"

@Test void wrongPasswordReportsAuthenticationFailure()
  // rag_readonly with password "not-the-password": error "authentication failed";
  // the result serialised with ObjectMapper contains neither "not-the-password" nor "jdbc:"
```

`EmbeddingModelInfoToolTest` uses `ApplicationContextRunner` with `new ConfigDataApplicationContextInitializer()` (loads the real `application.yml`) and `ModelConfig`:

```java
@Test void returnsConfiguredModelAndDimensions()
  // new EmbeddingModelInfoTool(context.getBean(EmbeddingModelProperties.class)).getEmbeddingModelInfo()
  // equals new EmbeddingModelInfo("Google Gemini via Spring AI", "gemini-embedding-001", 768)
@Test void overriddenPropertyChangesTheResult()
  // withPropertyValues(...embedding.text.options.model=other-model, ...dimensions=1536) => ("...", "other-model", 1536)
```

`McpConfigFileTest` reads `.mcp.json` with Jackson: one server `rag-debug`, `command` `"java"`, `args` exactly `["-jar", "target/ragcapstone.jar", "--spring.profiles.active=mcp"]`, `env` keys exactly `DB_URL`, `MCP_DB_USERNAME`, `MCP_DB_PASSWORD`, and every env value matches `^\$\{[A-Z_]+\}$` (references, never literal values).

`McpServerIT` (failsafe; needs `target/ragcapstone.jar`, so it asserts the file exists with a clear message). Run Flyway as `rag_app` first. Build the client with the MCP SDK 0.18.3 API (signatures confirmed against the jar):

```java
ServerParameters params = ServerParameters.builder(Path.of(System.getProperty("java.home"), "bin", "java").toString())
    .args("-jar", "target/ragcapstone.jar", "--spring.profiles.active=mcp")
    .env(Map.of("DB_URL", db.jdbcUrl("rag"), "MCP_DB_USERNAME", "rag_readonly",
                "MCP_DB_PASSWORD", PgvectorTestDatabase.READONLY_PASSWORD))
    .build();
McpSyncClient client = McpClient.sync(new StdioClientTransport(params, new JacksonMcpJsonMapper(new ObjectMapper())))
    .requestTimeout(Duration.ofSeconds(30)).build();
```

(`io.modelcontextprotocol.client.{McpClient,McpSyncClient}`, `io.modelcontextprotocol.client.transport.{ServerParameters,StdioClientTransport}`, `io.modelcontextprotocol.json.jackson2.JacksonMcpJsonMapper`, `io.modelcontextprotocol.spec.McpSchema`.)

```java
@Test void listsExactlyTheTwoToolsAndCallsBoth()
  // client.initialize(); serverInfo name "rag-debug";
  // listTools names containExactlyInAnyOrder("check_pgvector", "get_embedding_model_info");
  // callTool(new McpSchema.CallToolRequest("check_pgvector", Map.of())): text content parses as JSON with
  //   databaseReachable true and pgvectorInstalled true;
  // callTool("get_embedding_model_info"): model "gemini-embedding-001", dimensions 768
  // no GEMINI_API_KEY is provided to the child process (the mcp profile must not need it)
```

- [ ] **Step 2: Run the tests to verify they fail**

Run: `./mvnw -B test -Dtest='PgvectorStatusToolTest,EmbeddingModelInfoToolTest,McpConfigFileTest'`
Expected: FAIL (classes and `.mcp.json` do not exist).

- [ ] **Step 3: Implement the tools and the profile**

`PgvectorStatusTool.checkPgvector()` runs three fixed, parameter-free queries through the injected `JdbcTemplate`, all inside one `try` that catches `RuntimeException`:
- `SELECT version()`;
- `SELECT extversion FROM pg_extension WHERE extname = 'vector'` (no row = not installed);
- `SELECT relname AS name, n_live_tup AS row_estimate, pg_total_relation_size(relid) AS total_size FROM pg_stat_user_tables WHERE schemaname = current_schema() ORDER BY relname`.

On failure return `PgvectorStatus.unreachable(reason)` where `reason` is one of four fixed strings chosen by walking the exception's cause chain: any `SQLException` with SQLState starting `28` → `"authentication failed"`; else any with SQLState starting `08`, or a `ConnectException` → `"connection refused"`; else any message containing `"timed out"` → `"connection timed out"`; else `"database error"`. Log only the reason at WARN, never the exception, URL or credentials. The tool never throws for an unreachable database.

`EmbeddingModelInfoTool.getEmbeddingModelInfo()` returns `new EmbeddingModelInfo("Google Gemini via Spring AI", props.model(), props.dimensions())`. `@Tool` is `org.springframework.ai.tool.annotation.Tool`; give each tool a one-sentence `description` that says it is read-only. `McpToolsConfig`: `@Configuration(proxyBeanMethods = false) @Profile("mcp")` with a bean `ToolCallbackProvider ragDebugTools(PgvectorStatusTool, EmbeddingModelInfoTool)` returning `MethodToolCallbackProvider.builder().toolObjects(a, b).build()`.

`src/main/resources/application-mcp.yml` (stdout belongs to the MCP protocol, so nothing may write to it):

```yaml
spring:
  main:
    web-application-type: none
    banner-mode: "off"
  autoconfigure:
    exclude:
      - org.springframework.ai.model.google.genai.autoconfigure.chat.GoogleGenAiChatAutoConfiguration
      - org.springframework.ai.model.google.genai.autoconfigure.embedding.GoogleGenAiEmbeddingConnectionAutoConfiguration
      - org.springframework.ai.model.google.genai.autoconfigure.embedding.GoogleGenAiTextEmbeddingAutoConfiguration
      - org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration
      - org.springframework.boot.autoconfigure.data.jpa.JpaRepositoriesAutoConfiguration
  flyway:
    enabled: false
  datasource:
    username: ${MCP_DB_USERNAME}
    password: ${MCP_DB_PASSWORD}
    hikari:
      connection-timeout: 3000
      initialization-fail-timeout: -1   # start even when the database is down
  ai:
    chat:
      client:
        enabled: false
    mcp:
      server:
        enabled: true
        stdio: true
        name: rag-debug
logging:
  threshold:
    console: "OFF"
  file:
    name: logs/mcp.log
  structured:
    format:
      file: ecs
```

`.mcp.json`: server `rag-debug`, `command` `java`, `args` `["-jar", "target/ragcapstone.jar", "--spring.profiles.active=mcp"]`, `env` `{"DB_URL": "${DB_URL}", "MCP_DB_USERNAME": "${MCP_DB_USERNAME}", "MCP_DB_PASSWORD": "${MCP_DB_PASSWORD}"}`.

- [ ] **Step 4: Run the unit tests to verify they pass**

Run: `./mvnw -B test -Dtest='PgvectorStatusToolTest,EmbeddingModelInfoToolTest,McpConfigFileTest'`
Expected: PASS (4 + 2 + 1 tests).

- [ ] **Step 5: Run the end-to-end test against the real jar**

Run: `./mvnw -B verify -Dtest=NoSuchTest -Dsurefire.failIfNoSpecifiedTests=false -Dit.test=McpServerIT -Dspotless.check.skip=true`
Expected: PASS. If the client fails to initialise because the child wrote non-protocol text to stdout, the console log threshold is not honoured: add `src/main/resources/logback-spring.xml` with a `<springProfile name="mcp">` block that attaches only the file appender, and leave the rest of the profile as written. Never test the stdio server inside the test JVM (surefire uses that JVM's stdout).

- [ ] **Step 6: Commit**

```bash
git add src/main src/test .mcp.json
git commit -m "feat(mcp): add rag-debug stdio MCP server with check_pgvector and get_embedding_model_info"
```

### Task 6 [RagCapstone]: README and full verification

**Files:**
- Modify: `README.md` (keep its existing first paragraph; add the sections below)

**Interfaces:**
- Consumes: everything above; documents the behaviour users and Claude Code rely on.

- [ ] **Step 1: Write the README sections**

Add, in this order, each short and written as commands a developer can paste:
1. **Prerequisites**: JDK 21, Docker with Compose, a Gemini API key.
2. **Setup**: `cp .env.example .env`, edit the placeholders (and keep `DB_PASSWORD` equal to `RAG_APP_PASSWORD`, `MCP_DB_PASSWORD` equal to `RAG_READONLY_PASSWORD`, `GEMINI_API_KEY` set to a real key); `docker compose up -d`; note the init script runs only on the first start of an empty volume (`docker compose down -v` resets it).
3. **Export the variables** Spring Boot does not read `.env`: bash `set -a; source .env; set +a`; PowerShell loop that sets `$env:NAME` from each non-comment line.
4. **Run and health check**: `./mvnw spring-boot:run`, then `curl http://127.0.0.1:8080/actuator/health` returns `{"status":"UP"}` (`503` `{"status":"DOWN"}` when the database is unreachable). Without `GEMINI_API_KEY` the app refuses to start and names it.
5. **Project MCP server for Claude Code**: build the jar first (`./mvnw -DskipTests package`), export `DB_URL`, `MCP_DB_USERNAME`, `MCP_DB_PASSWORD` in the shell Claude Code is started from, open the project in Claude Code and approve the `rag-debug` server from `.mcp.json`; the tools are `check_pgvector` (database reachable, versions, per-table estimated rows and sizes; read-only) and `get_embedding_model_info` (provider, model, dimensions from `application.yml`). Its log is `logs/mcp.log` (git-ignored).
6. **Tests**: `./mvnw verify` (needs Docker; runs unit, Testcontainers and the jar-based end-to-end tests) and `./mvnw spotless:check` / `spotless:apply`.
7. **Configuration**: one table of every environment variable (name, used by app / MCP / Compose, purpose); model settings live in `application.yml`; secrets are never committed.

- [ ] **Step 2: Run the full verification**

Run: `./mvnw -B verify`
Expected: `BUILD SUCCESS`, with surefire tests from Tasks 2–5, failsafe `StartupFailureIT` and `McpServerIT`, and the Spotless check all passing.

- [ ] **Step 3: Manual acceptance check**

With Docker running: `docker compose up -d`, export the variables, `./mvnw spring-boot:run`, and confirm AC1 (`/actuator/health` is `UP`), then stop the app, unset `GEMINI_API_KEY`, start again, and confirm AC2 (the failure names `GEMINI_API_KEY`). Build the jar and, in Claude Code, call both tools to confirm AC3. Record anything that differs in the PR description.

- [ ] **Step 4: Check no secret or generated file is staged**

Run: `git status --short` and confirm there is no `.env`, `target/` or `logs/` entry. Run: `git diff --cached -- . ':!pom.xml' | grep -i -E "password|api[_-]?key" ` and confirm every hit is a placeholder or a variable name.

- [ ] **Step 5: Commit**

```bash
git add README.md
git commit -m "docs(readme): document setup, health check, MCP tools and tests"
```
