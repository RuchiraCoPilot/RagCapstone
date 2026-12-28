package com.ragcapstone.ingestion;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragcapstone.support.DocumentFixtures;
import com.ragcapstone.support.IngestionTestContext;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.io.ByteArrayResource;

@ExtendWith(OutputCaptureExtension.class)
class IngestionLoggingTest {

  private static final String BODY = "zebra-quartz-7731";
  private static final String TITLE = "title-marmot-5521";
  private static final String AUTHOR = "author-falcon-8842";
  private static final String EMAIL = "fake.user@example.com";
  private static final String CORRUPT_TEXT = "kiwi-granite-9913";

  private static DocumentSource source(String name, byte[] bytes) {
    return new DocumentSource(name, new ByteArrayResource(bytes));
  }

  private static List<DocumentSource> batch() {
    String text = BODY + " " + EMAIL;
    return List.of(
        source(
            "one.pdf",
            DocumentFixtures.pdfWithInfo(Map.of("title", TITLE, "author", AUTHOR), text)),
        source(
            "two.docx",
            DocumentFixtures.docxWithCoreProperties(
                Map.of("title", TITLE, "creator", AUTHOR), text)),
        source("three.pptx", DocumentFixtures.pptx(text)),
        source(
            "four.html",
            DocumentFixtures.htmlWithMeta(
                Map.of("title", TITLE, "author", AUTHOR), "<p>" + text + "</p>")),
        source(
            "broken.pdf",
            ("%PDF-1.7\n" + CORRUPT_TEXT + " garbage").getBytes(StandardCharsets.UTF_8)));
  }

  private static void process(List<DocumentSource> sources) {
    IngestionTestContext.runner()
        .run(ctx -> ctx.getBean(DocumentProcessingService.class).process(sources));
  }

  @Test
  void noDocumentChunkMetadataOrRedactedValueAppearsInAnyLog(CapturedOutput out) {
    process(batch());
    String log = out.getAll();
    assertThat(log).doesNotContain(BODY, TITLE, AUTHOR, EMAIL, CORRUPT_TEXT);
    for (String name : List.of("one.pdf", "two.docx", "three.pptx", "four.html", "broken.pdf")) {
      assertThat(log).contains(name);
    }
    assertThat(log).contains("CHUNKED").contains("UNREADABLE");
  }

  @Test
  void securityLoggerReceivesRedactionCountsAndScreeningDecisionsWithoutValues(CapturedOutput out) {
    process(List.of(source("one.docx", DocumentFixtures.docx(BODY + " " + EMAIL))));
    List<String> securityLines =
        out.getAll().lines().filter(line -> line.contains("ragcapstone.security")).toList();
    assertThat(securityLines).isNotEmpty();
    String joined = String.join("\n", securityLines);
    assertThat(joined).contains("EMAIL");
    assertThat(joined).containsPattern("EMAIL=1");
    assertThat(joined).containsPattern("[0-9a-f]{64}");
    assertThat(joined).contains("v1");
    assertThat(out.getAll()).doesNotContain(EMAIL);
  }

  @Test
  void skippedFilesAreLoggedAtWarnWithTheExceptionClassOnly(CapturedOutput out) {
    process(batch());
    List<String> warnings = out.getAll().lines().filter(line -> line.contains("WARN")).toList();
    assertThat(warnings)
        .anyMatch(l -> l.contains("broken.pdf") && l.contains("UnreadableDocumentException"));
    assertThat(String.join("\n", warnings)).doesNotContain(CORRUPT_TEXT);
  }
}
