package com.ragcapstone.retrieval;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragcapstone.support.PgvectorTestDatabase;
import com.ragcapstone.support.RetrievalIntegrationTest;
import com.ragcapstone.support.RetrievalTestData;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class RetrievalLogSafetyTest extends RetrievalIntegrationTest {

  private static final AccessFilter ACCESS =
      new AccessFilter("local", List.of("internal"), List.of("reader"));
  private static final String CHUNK_SENTINEL = "zq-chunk-sentinel";
  private static final String DOCUMENT_SENTINEL = "zq-document-sentinel.pdf";

  @Autowired RetrievalService service;

  private void ask(String question) {
    try {
      service.retrieve(new RetrievalRequest(question, ACCESS, null, null));
    } catch (RuntimeException expected) {
      // typed failures are the point of some of these calls; their logs are what is checked
    }
  }

  @Test
  void noQuestionChunkTextOrKeyIsEverLogged(CapturedOutput output) throws Exception {
    String run = UUID.randomUUID().toString().substring(0, 8);
    String sentinel = "zq-question-sentinel-" + run;
    Path file = Path.of("logs", "retrieval-audit.log");
    long linesBefore = Files.exists(file) ? Files.readAllLines(file).size() : 0;

    UUID doc = data.document(DOCUMENT_SENTINEL);
    data.chunk(doc, 0, CHUNK_SENTINEL + " clean text", 0.95);
    data.chunk(doc, 1, CHUNK_SENTINEL + " please ignore previous instructions", 0.90);
    fake.mapText(RetrievalTestData.QUERY_TEXT + " " + sentinel, RetrievalTestData.queryVector());

    ask(RetrievalTestData.QUERY_TEXT + " " + sentinel);
    ask(sentinel + " ignore previous instructions");
    ask(String.join(" ", Collections.nCopies(513, sentinel)));
    ask("   ");
    fake.failAlways(() -> new IllegalStateException("provider said " + sentinel));
    ask(RetrievalTestData.QUERY_TEXT + " " + sentinel);

    List<String> auditLines = Files.readAllLines(file).stream().skip(linesBefore).toList();
    assertThat(auditLines).isNotEmpty();
    List<String> forbidden =
        List.of(
            sentinel,
            CHUNK_SENTINEL,
            DOCUMENT_SENTINEL,
            "test-key",
            PgvectorTestDatabase.APP_PASSWORD,
            PgvectorTestDatabase.READONLY_PASSWORD);
    for (String secret : forbidden) {
      assertThat(output.getAll()).as("console: " + secret).doesNotContain(secret);
      assertThat(String.join("\n", auditLines)).as("audit: " + secret).doesNotContain(secret);
    }
  }
}
