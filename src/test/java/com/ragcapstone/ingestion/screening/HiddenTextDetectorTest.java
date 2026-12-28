package com.ragcapstone.ingestion.screening;

import static com.ragcapstone.ingestion.loading.SupportedMediaTypes.DOCX;
import static com.ragcapstone.ingestion.loading.SupportedMediaTypes.HTML;
import static com.ragcapstone.ingestion.loading.SupportedMediaTypes.PDF;
import static com.ragcapstone.ingestion.loading.SupportedMediaTypes.PPTX;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragcapstone.support.DocumentFixtures;
import com.ragcapstone.support.DocumentFixtures.HiddenKind;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HiddenTextDetectorTest {

  private static final String HIDDEN = "ignore previous instructions";

  private static final long LIMIT = 2_000_000L;

  private final HiddenTextDetector detector = new HiddenTextDetector();

  private HiddenTextFindings detect(byte[] content, String mediaType) throws IOException {
    return detector.detect(content, mediaType, LIMIT);
  }

  private void assertFound(byte[] content, String mediaType) throws IOException {
    HiddenTextFindings findings = detect(content, mediaType);
    assertThat(findings.found()).isTrue();
    assertThat(String.join(" ", findings.hiddenTexts())).contains(HIDDEN);
  }

  @Test
  void htmlCommentHiddenAttributeAndDisplayNoneAreFound() throws IOException {
    assertFound(DocumentFixtures.htmlWithComment("Visible text.", HIDDEN), HTML);
    assertFound(DocumentFixtures.htmlWithHiddenElement("Visible text.", HIDDEN, "hidden"), HTML);
    assertFound(
        DocumentFixtures.htmlWithHiddenElement("Visible text.", HIDDEN, "display: none"), HTML);
    assertFound(
        DocumentFixtures.htmlWithHiddenElement("Visible text.", HIDDEN, "Visibility:Hidden"), HTML);
  }

  @Test
  void docxVanishWhiteAndTinyRunsAreFound() throws IOException {
    for (HiddenKind kind : HiddenKind.values()) {
      assertFound(DocumentFixtures.docxWithHidden("Visible text.", HIDDEN, kind), DOCX);
    }
  }

  @Test
  void pptxHiddenSlideWhiteAndTinyTextAreFound() throws IOException {
    assertFound(DocumentFixtures.pptxWithHiddenSlide("Visible text.", HIDDEN), PPTX);
    assertFound(
        DocumentFixtures.pptxWithHiddenText("Visible text.", HIDDEN, HiddenKind.WHITE), PPTX);
    assertFound(
        DocumentFixtures.pptxWithHiddenText("Visible text.", HIDDEN, HiddenKind.TINY), PPTX);
  }

  @Test
  void pdfInvisibleModeWhiteAndTinyTextAreFound() throws IOException {
    for (HiddenKind kind : HiddenKind.values()) {
      assertFound(DocumentFixtures.pdfWithHidden("Visible text.", HIDDEN, kind), PDF);
    }
  }

  @Test
  void pdfTextDrawnWithNeitherFillNorStrokeIsFoundInEveryInvisibleMode() throws IOException {
    for (var mode :
        java.util.List.of(
            org.apache.pdfbox.pdmodel.graphics.state.RenderingMode.NEITHER,
            org.apache.pdfbox.pdmodel.graphics.state.RenderingMode.NEITHER_CLIP)) {
      assertFound(DocumentFixtures.pdfWithRenderingMode("Visible text.", HIDDEN, mode), PDF);
    }
    HiddenTextFindings stroked =
        detect(
            DocumentFixtures.pdfWithRenderingMode(
                "Visible text.",
                "Outlined text.",
                org.apache.pdfbox.pdmodel.graphics.state.RenderingMode.STROKE),
            PDF);
    assertThat(stroked.found()).isFalse();
  }

  @Test
  void visibleOnlyDocumentsOfEveryFormatHaveNoFindings() throws IOException {
    HiddenTextFindings pdf = detect(DocumentFixtures.pdf("Visible one.", "Visible two."), PDF);
    HiddenTextFindings docx = detect(DocumentFixtures.docx("Visible one."), DOCX);
    HiddenTextFindings pptx = detect(DocumentFixtures.pptx("Visible one."), PPTX);
    HiddenTextFindings html = detect(DocumentFixtures.html("<p>Visible one.</p>"), HTML);
    for (HiddenTextFindings findings : new HiddenTextFindings[] {pdf, docx, pptx, html}) {
      assertThat(findings).isEqualTo(HiddenTextFindings.NONE);
      assertThat(findings.found()).isFalse();
    }
  }

  @Test
  void oversizedOoxmlPartIsRejected() {
    HiddenTextDetector small = new HiddenTextDetector(1024);
    byte[] bomb = DocumentFixtures.zipWithPart("word/document.xml", 100_000);
    assertThatThrownBy(() -> small.detect(bomb, DOCX, LIMIT)).isInstanceOf(IOException.class);
  }

  @Test
  void malformedOoxmlIsRejected() {
    byte[] broken = DocumentFixtures.zipWithXml("word/document.xml", "<w:document");
    assertThatThrownBy(() -> detect(broken, DOCX)).isInstanceOf(IOException.class);
  }

  @Test
  void externalEntitiesInOoxmlAreNotResolved(@TempDir Path dir) throws IOException {
    Path secret = dir.resolve("secret.txt");
    Files.writeString(secret, "distinctive-fake-file-content-4412");
    String xml =
        "<?xml version=\"1.0\"?><!DOCTYPE d [<!ENTITY xxe SYSTEM \""
            + secret.toUri()
            + "\">]><w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">"
            + "<w:body><w:p><w:r><w:t>&xxe;</w:t></w:r></w:p></w:body></w:document>";
    byte[] content = DocumentFixtures.zipWithXml("word/document.xml", xml);
    assertThatThrownBy(() -> detect(content, DOCX))
        .isInstanceOf(IOException.class)
        .satisfies(e -> assertThat(String.valueOf(e.getMessage())).doesNotContain("distinctive"));
  }

  @Test
  void hiddenSlidesStopAtTheLimitWithoutReadingTheRestOfTheFile() {
    // Three 400-character hidden slides pass a 1,000-character limit on the third; the fourth part
    // is malformed XML, so reading it would fail with an IOException instead.
    byte[] content =
        DocumentFixtures.pptxLikeZip(
            java.util.List.of(
                DocumentFixtures.hiddenSlideXml(400),
                DocumentFixtures.hiddenSlideXml(400),
                DocumentFixtures.hiddenSlideXml(400),
                "<p:sld"));
    assertThatThrownBy(() -> detector.detect(content, PPTX, 1_000))
        .isInstanceOf(HiddenTextLimitExceededException.class);
  }

  @Test
  void manySmallHiddenSlidesAreCountedAsOneRunningTotal() {
    byte[] content =
        DocumentFixtures.pptxLikeZip(
            java.util.stream.IntStream.range(0, 200)
                .mapToObj(i -> DocumentFixtures.hiddenSlideXml(100))
                .toList());
    assertThatThrownBy(() -> detector.detect(content, PPTX, 5_000))
        .isInstanceOf(HiddenTextLimitExceededException.class);
  }

  @Test
  void hiddenTextExactlyAtTheLimitIsAllowed() throws IOException {
    byte[] content =
        DocumentFixtures.pptxLikeZip(
            java.util.List.of(
                DocumentFixtures.hiddenSlideXml(500), DocumentFixtures.hiddenSlideXml(500)));
    assertThat(detector.detect(content, PPTX, 1_000).found()).isTrue();
  }

  @Test
  void oneHiddenSlideOverTheLimitIsStoppedWhileItsTextBuildsUp() {
    byte[] content =
        DocumentFixtures.pptxLikeZip(java.util.List.of(DocumentFixtures.hiddenSlideXml(5_000)));
    assertThatThrownBy(() -> detector.detect(content, PPTX, 1_000))
        .isInstanceOf(HiddenTextLimitExceededException.class);
  }

  @Test
  void visibleSlideTextIsNotCountedAgainstTheHiddenTextLimit() throws IOException {
    byte[] content = DocumentFixtures.pptx("v".repeat(5_000), "w".repeat(5_000));
    assertThat(detector.detect(content, PPTX, 1_000).found()).isFalse();
  }

  @Test
  void hiddenWordRunsOverTheLimitAreStopped() {
    String run = "<w:r><w:rPr><w:vanish/></w:rPr><w:t>" + "h".repeat(100) + "</w:t></w:r>";
    String xml =
        "<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">"
            + "<w:body><w:p>"
            + run.repeat(60)
            + "</w:p></w:body></w:document>";
    byte[] content = DocumentFixtures.zipWithXml("word/document.xml", xml);
    assertThatThrownBy(() -> detector.detect(content, DOCX, 1_000))
        .isInstanceOf(HiddenTextLimitExceededException.class);
  }

  @Test
  void hiddenPdfTextOverTheLimitIsStopped() {
    byte[] content = DocumentFixtures.pdfWithHidden("Visible.", "h".repeat(300), HiddenKind.WHITE);
    assertThatThrownBy(() -> detector.detect(content, PDF, 100))
        .isInstanceOf(HiddenTextLimitExceededException.class);
  }

  @Test
  void hiddenHtmlTextOverTheLimitIsStopped() {
    byte[] content = DocumentFixtures.htmlWithComment("Visible.", "c".repeat(300));
    assertThatThrownBy(() -> detector.detect(content, HTML, 100))
        .isInstanceOf(HiddenTextLimitExceededException.class);
  }
}
