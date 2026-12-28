package com.ragcapstone.ingestion.loading;

import static com.ragcapstone.ingestion.loading.SupportedMediaTypes.DOCX;
import static com.ragcapstone.ingestion.loading.SupportedMediaTypes.HTML;
import static com.ragcapstone.ingestion.loading.SupportedMediaTypes.PDF;
import static com.ragcapstone.ingestion.loading.SupportedMediaTypes.PPTX;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.ragcapstone.config.IngestionProperties;
import com.ragcapstone.ingestion.DocumentSource;
import com.ragcapstone.ingestion.screening.HiddenTextDetector;
import com.ragcapstone.ingestion.screening.HiddenTextFindings;
import com.ragcapstone.support.DocumentFixtures;
import com.ragcapstone.support.IngestionTestContext;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Map;
import java.util.function.Consumer;
import org.apache.tika.parser.AutoDetectParser;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

class DocumentLoaderServiceTest {

  private static final String PHRASE = "zebra-quartz-7731";

  private static void withLoader(
      ApplicationContextRunner runner, Consumer<DocumentLoaderService> c) {
    runner.run(ctx -> {
      assertThat(ctx).hasNotFailed();
      c.accept(ctx.getBean(DocumentLoaderService.class));
    });
  }

  private static void withLoader(Consumer<DocumentLoaderService> c) {
    withLoader(IngestionTestContext.runner(), c);
  }

  private static DocumentSource source(String name, byte[] bytes) {
    return new DocumentSource(name, new ByteArrayResource(bytes));
  }

  private static String sha256(byte[] bytes) throws Exception {
    return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
  }

  private static String allText(LoadedDocument doc) {
    return String.join("\n", doc.pages());
  }

  @Test
  void tikaParsesEachSupportedFormat() {
    withLoader(loader -> {
      LoadedDocument pdf =
          loader.load(source("a.pdf", DocumentFixtures.pdf("Page text " + PHRASE)));
      assertThat(allText(pdf)).contains(PHRASE);
      assertThat(pdf.mediaType()).isEqualTo(PDF);
      LoadedDocument docx = loader.load(source("a.docx", DocumentFixtures.docx(PHRASE)));
      assertThat(allText(docx)).contains(PHRASE);
      assertThat(docx.mediaType()).isEqualTo(DOCX);
      LoadedDocument pptx = loader.load(source("a.pptx", DocumentFixtures.pptx(PHRASE)));
      assertThat(allText(pptx)).contains(PHRASE);
      assertThat(pptx.mediaType()).isEqualTo(PPTX);
      LoadedDocument html =
          loader.load(source("a.html", DocumentFixtures.html("<p>" + PHRASE + "</p>")));
      assertThat(allText(html)).contains(PHRASE);
      assertThat(html.mediaType()).isEqualTo(HTML);
    });
  }

  @Test
  void typeIsDetectedFromContentNotFromTheFileName() {
    withLoader(loader -> {
      LoadedDocument pdf = loader.load(source("notes.txt", DocumentFixtures.pdf(PHRASE)));
      assertThat(pdf.mediaType()).isEqualTo(PDF);
      assertThat(pdf.isPdf()).isTrue();
      LoadedDocument html =
          loader.load(source("report.pdf", DocumentFixtures.html("<p>" + PHRASE + "</p>")));
      assertThat(html.mediaType()).isEqualTo(HTML);
      assertThat(html.isPdf()).isFalse();
    });
  }

  @Test
  void pdfPagesAreSeparateSegmentsAndCounted() {
    withLoader(loader -> {
      LoadedDocument pdf =
          loader.load(source("a.pdf", DocumentFixtures.pdf("page one text", "page two text")));
      assertThat(pdf.pages()).hasSize(2);
      assertThat(pdf.pages().get(0)).contains("page one text");
      assertThat(pdf.pages().get(1)).contains("page two text");
      assertThat(pdf.pageCount()).isEqualTo(2);
      assertThat(loader.load(source("a.docx", DocumentFixtures.docx("x"))).pageCount()).isNull();
    });
  }

  @Test
  void sha256AndRandomDocumentIdAreSet() throws Exception {
    byte[] bytes = DocumentFixtures.docx(PHRASE);
    String expected = sha256(bytes);
    withLoader(loader -> {
      LoadedDocument first = loader.load(source("a.docx", bytes));
      LoadedDocument second = loader.load(source("a.docx", bytes));
      assertThat(first.sha256()).isEqualTo(expected);
      assertThat(first.documentId()).isNotNull().isNotEqualTo(second.documentId());
      assertThat(first.documentName()).isEqualTo("a.docx");
    });
  }

  @Test
  void metadataValuesAreCollected() {
    withLoader(loader -> {
      Map<String, String> info =
          Map.of(
              "title", "T-title", "author", "A-author", "subject", "S-subject", "keywords", "K-kw");
      Map<String, String> pdf =
          loader.load(source("a.pdf", DocumentFixtures.pdfWithInfo(info, "hello"))).metadata();
      assertThat(pdf.get("title")).isEqualTo("T-title");
      assertThat(pdf.get("creator")).isEqualTo("A-author");
      assertThat(pdf.get("subject")).isEqualTo("S-subject");
      assertThat(pdf.get("keywords")).isEqualTo("K-kw");

      Map<String, String> props =
          Map.of(
              "title",
              "T-title",
              "creator",
              "A-author",
              "subject",
              "S-subject",
              "description",
              "D-desc",
              "keywords",
              "K-kw");
      Map<String, String> docx =
          loader
              .load(source("a.docx", DocumentFixtures.docxWithCoreProperties(props, "hi")))
              .metadata();
      assertThat(docx.get("title")).isEqualTo("T-title");
      assertThat(docx.get("creator")).isEqualTo("A-author");
      assertThat(docx.get("subject")).isEqualTo("S-subject");
      assertThat(docx.get("description")).isEqualTo("D-desc");
      assertThat(docx.get("keywords")).isEqualTo("K-kw");

      Map<String, String> meta =
          Map.of(
              "title",
              "T-title",
              "author",
              "A-author",
              "description",
              "D-desc",
              "keywords",
              "K-kw");
      Map<String, String> html =
          loader.load(source("a.html", DocumentFixtures.htmlWithMeta(meta, "hi"))).metadata();
      assertThat(html.get("title")).isEqualTo("T-title");
      assertThat(html.get("creator")).isEqualTo("A-author");
      assertThat(html.get("description")).isEqualTo("D-desc");
      assertThat(html.get("keywords")).isEqualTo("K-kw");
    });
  }

  @Test
  void hiddenTextFindingsAreCarried() {
    withLoader(loader -> {
      LoadedDocument doc =
          loader.load(
              source("a.html", DocumentFixtures.htmlWithComment("visible", "hidden words")));
      assertThat(doc.hiddenText().found()).isTrue();
      assertThat(
              loader.load(source("b.html", DocumentFixtures.html("<p>x</p>"))).hiddenText().found())
          .isFalse();
    });
  }

  @Test
  void unsupportedTypeIsRejectedWithItsHashAndType() throws Exception {
    byte[] text = "just some plain text".getBytes(StandardCharsets.UTF_8);
    withLoader(loader -> {
      assertThatThrownBy(() -> loader.load(source("a.txt", text)))
          .isInstanceOfSatisfying(
              UnsupportedDocumentTypeException.class,
              e -> {
                assertThat(e.sha256()).isNotNull();
                assertThat(e.mediaType()).isEqualTo("text/plain");
              });
      assertThatThrownBy(() -> loader.load(source("empty.pdf", new byte[0])))
          .isInstanceOfSatisfying(
              UnsupportedDocumentTypeException.class,
              e ->
                  assertThat(e.sha256())
                      .isEqualTo(
                          "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"));
    });
  }

  @Test
  void corruptPdfIsUnreadable() {
    withLoader(loader ->
        assertThatThrownBy(() -> loader.load(source("bad.pdf", DocumentFixtures.corruptPdf())))
            .isInstanceOf(UnreadableDocumentException.class));
  }

  @Test
  void encryptedPdfIsUnreadable() {
    withLoader(loader ->
        assertThatThrownBy(
                () -> loader.load(source("locked.pdf", DocumentFixtures.encryptedPdf(PHRASE))))
            .isInstanceOf(UnreadableDocumentException.class));
  }

  @Test
  void textOverTheCharacterLimitIsTooLarge() {
    withLoader(
        IngestionTestContext.runner("rag.ingestion.max-extracted-characters=50"),
        loader ->
            assertThatThrownBy(() ->
                    loader.load(source("long.docx", DocumentFixtures.docx("word ".repeat(100)))))
                .isInstanceOf(DocumentTooLargeException.class));
  }

  @Test
  void parseTimeoutIsUnreadable() {
    String[] pages = new String[300];
    java.util.Arrays.fill(pages, "page text");
    byte[] manyPages = DocumentFixtures.pdf(pages);
    withLoader(
        IngestionTestContext.runner("rag.ingestion.parse-timeout=1ms"),
        loader ->
            assertThatThrownBy(() -> loader.load(source("many.pdf", manyPages)))
                .isInstanceOf(UnreadableDocumentException.class));
  }

  @Test
  void imageOnlyPdfLoadsWithBlankPages() {
    withLoader(loader -> {
      LoadedDocument doc = loader.load(source("scan.pdf", DocumentFixtures.imageOnlyPdf()));
      assertThat(doc.pages()).isNotEmpty();
      assertThat(doc.pages()).allMatch(String::isBlank);
    });
  }

  @Test
  void exceptionsNeverCarryDocumentText() {
    byte[] corrupt = ("%PDF-1.7\n" + PHRASE + " garbage").getBytes(StandardCharsets.UTF_8);
    byte[] plain = PHRASE.getBytes(StandardCharsets.UTF_8);
    withLoader(loader -> {
      assertThatThrownBy(() -> loader.load(source("a.pdf", corrupt)))
          .satisfies(e -> assertNoText(e));
      assertThatThrownBy(() -> loader.load(source("a.txt", plain))).satisfies(e -> assertNoText(e));
    });
  }

  private static void assertNoText(Throwable t) {
    for (Throwable c = t; c != null; c = c.getCause()) {
      assertThat(String.valueOf(c.getMessage())).doesNotContain(PHRASE);
    }
  }

  /** A loader whose hidden-text detector is replaced by {@code detector}; all else is real. */
  private static void withLoaderUsing(
      HiddenTextDetector detector, String property, Consumer<DocumentLoaderService> c) {
    IngestionTestContext.runner(property)
        .run(ctx -> {
          assertThat(ctx).hasNotFailed();
          c.accept(
              new DocumentLoaderService(
                  ctx.getBean(AutoDetectParser.class),
                  ctx.getBean("tikaParseExecutor", ThreadPoolTaskExecutor.class),
                  detector,
                  ctx.getBean(IngestionProperties.class)));
        });
  }

  @Test
  void hiddenTextInspectionThatNeverReturnsIsCutOffByTheParseTimeout() {
    HiddenTextDetector neverReturns =
        new HiddenTextDetector() {
          @Override
          public HiddenTextFindings detect(byte[] content, String mediaType) {
            try {
              Thread.sleep(Duration.ofMinutes(5));
            } catch (InterruptedException e) {
              Thread.currentThread().interrupt();
            }
            return HiddenTextFindings.NONE;
          }
        };
    withLoaderUsing(
        neverReturns,
        "rag.ingestion.parse-timeout=300ms",
        loader ->
            assertTimeoutPreemptively(
                Duration.ofSeconds(20),
                () ->
                    assertThatThrownBy(
                            () -> loader.load(source("a.docx", DocumentFixtures.docx(PHRASE))))
                        .isInstanceOf(UnreadableDocumentException.class)));
  }

  @Test
  void hiddenTextOverTheCharacterLimitIsTooLarge() {
    HiddenTextDetector lots =
        new HiddenTextDetector() {
          @Override
          public HiddenTextFindings detect(byte[] content, String mediaType) {
            return new HiddenTextFindings(java.util.List.of("h".repeat(40), "h".repeat(40)));
          }
        };
    withLoaderUsing(
        lots,
        "rag.ingestion.max-extracted-characters=50",
        loader ->
            assertThatThrownBy(() -> loader.load(source("a.docx", DocumentFixtures.docx("hi"))))
                .isInstanceOf(DocumentTooLargeException.class));
  }
}
