package com.ragcapstone.ingest;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragcapstone.support.DocumentFixtures;
import com.ragcapstone.support.IngestIntegrationTest;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;

@ExtendWith(OutputCaptureExtension.class)
class NoContentInLogsTest extends IngestIntegrationTest {

  private static final String STORED_PHRASE = "zebra-quartz-7731";
  private static final String QUARANTINED_PHRASE = "walrus-basil-4410";
  private static final String FAILED_PHRASE = "otter-maple-9902";
  private static final String EMAIL = "jane.logleak@example.com";
  private static final String WRONG_KEY = "wrong-key-value-xyz";

  private HttpStatusCode upload(String name, byte[] bytes, String key) {
    MultiValueMap<String, Object> parts = new LinkedMultiValueMap<>();
    parts.add(
        "file",
        new ByteArrayResource(bytes) {
          @Override
          public String getFilename() {
            return name;
          }
        });
    HttpHeaders headers = new HttpHeaders();
    headers.setContentType(MediaType.MULTIPART_FORM_DATA);
    headers.set("X-API-Key", key);
    return rest.exchange(
            "/api/ingest", HttpMethod.POST, new HttpEntity<>(parts, headers), String.class)
        .getStatusCode();
  }

  private static byte[] partiallyQuarantinedDocx() {
    String text =
        IngestServiceTest.sentences(150, 58)
            .replace("say something else", "say " + QUARANTINED_PHRASE);
    List<String> paragraphs = new ArrayList<>();
    for (int i = 0; i < text.length(); i += 1500) {
      paragraphs.add(text.substring(i, Math.min(text.length(), i + 1500)));
    }
    return DocumentFixtures.docx(paragraphs.toArray(new String[0]));
  }

  @Test
  void noDocumentChunkQuarantinedTextOrSecretAppearsInAnyLog(CapturedOutput out) {
    assertThat(
            upload(
                    "stored.pdf",
                    DocumentFixtures.pdf(
                        "A page about gardens, " + STORED_PHRASE + ", write to " + EMAIL),
                    TEST_API_KEY)
                .is2xxSuccessful())
        .isTrue();
    assertThat(upload("partial.docx", partiallyQuarantinedDocx(), TEST_API_KEY).is2xxSuccessful())
        .isTrue();
    fake.failAlways(() -> new IllegalStateException("boom " + FAILED_PHRASE));
    assertThat(
            upload(
                    "failed.pdf",
                    DocumentFixtures.pdf("A page about rivers, " + FAILED_PHRASE),
                    TEST_API_KEY)
                .value())
        .isEqualTo(502);
    assertThat(upload("wrongkey.pdf", DocumentFixtures.pdf("About hills."), WRONG_KEY).value())
        .isEqualTo(401);

    String logs = out.getAll();
    assertThat(logs)
        .doesNotContain(STORED_PHRASE)
        .doesNotContain(QUARANTINED_PHRASE)
        .doesNotContain(FAILED_PHRASE)
        .doesNotContain(EMAIL)
        .doesNotContain(TEST_API_KEY)
        .doesNotContain(WRONG_KEY);
    assertThat(logs)
        .contains("decision=STORED")
        .contains("decision=PARTIALLY_QUARANTINED")
        .contains("decision=FAILED");
    assertThat(logs).contains("Upload rejected: missing or wrong API key");
  }
}
