package com.ragcapstone.ingest;

import static com.ragcapstone.ingest.IngestServiceTest.source;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragcapstone.error.AppError;
import com.ragcapstone.support.DocumentFixtures;
import com.ragcapstone.support.IngestIntegrationTest;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = "rag.ingestion.max-extracted-characters=200")
class IngestServiceRejectionTest extends IngestIntegrationTest {

  @Autowired IngestService service;

  private void expectRejected(String name, byte[] bytes, HttpStatus status, String code) {
    assertThatThrownBy(() -> service.ingest(source(name, bytes), "req-" + name))
        .isInstanceOfSatisfying(
            AppError.class,
            e -> {
              assertThat(e.status()).as(name).isEqualTo(status);
              assertThat(e.code()).as(name).isEqualTo(code);
            });
    Map<String, Object> audit =
        jdbc.queryForMap(
            "SELECT decision, reason FROM ingestion_audit_records WHERE request_id = ?",
            "req-" + name);
    assertThat(audit).containsEntry("decision", "REJECTED").containsEntry("reason", code);
  }

  @Test
  void everyRejectedStatusMapsToItsErrorAndAuditsRejected() {
    expectRejected(
        "notes.txt",
        "plain text".getBytes(StandardCharsets.UTF_8),
        HttpStatus.UNSUPPORTED_MEDIA_TYPE,
        "UNSUPPORTED_FILE_TYPE");
    expectRejected(
        "bad.pdf",
        DocumentFixtures.corruptPdf(),
        HttpStatus.UNPROCESSABLE_ENTITY,
        "UNREADABLE_DOCUMENT");
    expectRejected(
        "locked.pdf",
        DocumentFixtures.encryptedPdf("secret"),
        HttpStatus.UNPROCESSABLE_ENTITY,
        "UNREADABLE_DOCUMENT");
    expectRejected(
        "scan.pdf",
        DocumentFixtures.imageOnlyPdf(),
        HttpStatus.UNPROCESSABLE_ENTITY,
        "EMPTY_DOCUMENT");
    expectRejected(
        "huge.docx",
        DocumentFixtures.docx("word ".repeat(100)),
        HttpStatus.PAYLOAD_TOO_LARGE,
        "DOCUMENT_TOO_LARGE");
    assertThat(jdbc.queryForObject("SELECT count(*) FROM document_chunks", Integer.class)).isZero();
  }
}
