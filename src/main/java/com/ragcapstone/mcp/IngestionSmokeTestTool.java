package com.ragcapstone.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragcapstone.config.McpProperties;
import com.ragcapstone.ingestion.DocumentProcessingService;
import com.ragcapstone.ingestion.DocumentResult;
import com.ragcapstone.ingestion.DocumentSource;
import com.ragcapstone.ingestion.DocumentStatus;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpTimeoutException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

/**
 * Live end-to-end check for Claude Code: uploads the bundled sample to the running app, then reads
 * the stored rows back through the read-only role. Never throws and never includes the key.
 */
@Component
@Profile("mcp")
public class IngestionSmokeTestTool {

  private static final Logger LOG = LoggerFactory.getLogger(IngestionSmokeTestTool.class);
  private static final ObjectMapper JSON = new ObjectMapper();

  static final String SAMPLE_NAME = "ragcapstone-smoke-test.pdf";
  private static final String SAMPLE_PATH = "mcp/" + SAMPLE_NAME;

  /** The status and body of the app's answer. */
  private record Answer(int status, String body) {}

  private final DocumentProcessingService processing;
  private final McpProperties props;
  private final SmokeTestStoreReader reader;

  public IngestionSmokeTestTool(
      DocumentProcessingService processing, McpProperties props, SmokeTestStoreReader reader) {
    this.processing = processing;
    this.props = props;
    this.reader = reader;
  }

  @Tool(
      name = "run_ingestion_test",
      description =
          "Uploads a bundled 10-page sample PDF to the running app (POST /api/ingest) and checks"
              + " that the stored chunks match the expected count. Needs the app running and"
              + " RAG_API_KEY set. Returns pass/fail as JSON. The sample stays in the library.")
  public SmokeTestResult runIngestionTest() {
    try {
      return run();
    } catch (RuntimeException | IOException e) {
      LOG.warn("run_ingestion_test failed exception={}", e.getClass().getSimpleName());
      return SmokeTestResult.failed(SAMPLE_NAME, "the smoke test could not run");
    }
  }

  private SmokeTestResult run() throws IOException {
    if (props.apiKey() == null || props.apiKey().isBlank()) {
      return SmokeTestResult.failed(SAMPLE_NAME, "RAG_API_KEY is not set");
    }
    Resource sample = new ClassPathResource(SAMPLE_PATH);
    byte[] bytes = sample.getContentAsByteArray();
    DocumentResult local =
        processing
            .process(List.of(new DocumentSource(SAMPLE_NAME, new ByteArrayResource(bytes))))
            .documents()
            .get(0);
    if (local.status() != DocumentStatus.CHUNKED
        || local.screening().flagged()
        || local.chunks().stream().anyMatch(chunk -> chunk.flagged())) {
      return SmokeTestResult.failed(SAMPLE_NAME, "the bundled sample did not chunk cleanly");
    }
    return upload(bytes, local.chunks().size());
  }

  private SmokeTestResult upload(byte[] bytes, int expected) {
    long started = System.nanoTime();
    Answer response;
    try {
      response = post(bytes);
    } catch (ResourceAccessException e) {
      return SmokeTestResult.failed(SAMPLE_NAME, unreachable(e));
    }
    long latency = (System.nanoTime() - started) / 1_000_000;
    JsonNode body = parse(response.body());
    if (response.status() < 200 || response.status() >= 300) {
      String code = body.at("/error/code").asText("HTTP " + response.status());
      return SmokeTestResult.failed(SAMPLE_NAME, code);
    }
    return verify(body.path("data"), expected, latency);
  }

  private SmokeTestResult verify(JsonNode data, int expected, long latency) {
    UUID documentId = UUID.fromString(data.path("documentId").asText());
    int responded = data.path("chunkCount").asInt();
    int stored = reader.storedChunkCount(documentId);
    List<SmokeTestResult.Check> checks = new ArrayList<>();
    checks.add(new SmokeTestResult.Check("app responded 200/201", true, null));
    checks.add(check("response count = expected", responded, expected));
    checks.add(check("stored rows = expected", stored, expected));
    checks.add(
        check(
            "every embedding has 768 dimensions",
            reader.chunksWith768Dimensions(documentId),
            stored));
    checks.add(check("no chunks quarantined", data.path("quarantinedChunkCount").asInt(), 0));
    boolean passed = checks.stream().allMatch(SmokeTestResult.Check::passed);
    return new SmokeTestResult(
        passed,
        SAMPLE_NAME,
        documentId.toString(),
        expected,
        responded,
        stored,
        latency,
        checks,
        null);
  }

  private static SmokeTestResult.Check check(String name, int actual, int expected) {
    boolean ok = actual == expected;
    return new SmokeTestResult.Check(
        name, ok, ok ? null : "expected " + expected + " but was " + actual);
  }

  private Answer post(byte[] bytes) {
    JdkClientHttpRequestFactory factory =
        new JdkClientHttpRequestFactory(
            HttpClient.newBuilder().connectTimeout(props.smokeTestTimeout()).build());
    factory.setReadTimeout(props.smokeTestTimeout());
    MultiValueMap<String, Object> parts = new LinkedMultiValueMap<>();
    parts.add(
        "file",
        new ByteArrayResource(bytes) {
          @Override
          public String getFilename() {
            return SAMPLE_NAME;
          }
        });
    return RestClient.builder()
        .requestFactory(factory)
        .build()
        .post()
        .uri(URI.create(props.appBaseUrl() + "/api/ingest"))
        .header("X-API-Key", props.apiKey())
        .contentType(MediaType.MULTIPART_FORM_DATA)
        .body(parts)
        .exchange((request, answer) ->
            new Answer(answer.getStatusCode().value(), answer.bodyTo(String.class)));
  }

  private String unreachable(ResourceAccessException e) {
    URI base = URI.create(props.appBaseUrl());
    if (e.getCause() instanceof HttpTimeoutException
        || e.getCause() instanceof java.net.SocketTimeoutException) {
      return "app did not answer within " + props.smokeTestTimeout().toSeconds() + " s";
    }
    return "app not reachable at " + base.getHost() + ":" + base.getPort();
  }

  private static JsonNode parse(String body) {
    try {
      return body == null || body.isBlank() ? JSON.createObjectNode() : JSON.readTree(body);
    } catch (IOException e) {
      return JSON.createObjectNode();
    }
  }
}
