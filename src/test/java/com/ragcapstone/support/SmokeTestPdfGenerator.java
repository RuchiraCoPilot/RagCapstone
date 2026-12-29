package com.ragcapstone.support;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

/**
 * Writes the sample PDF {@code run_ingestion_test} uploads: ten pages of neutral, invented text, no
 * personal data, no injection phrases, no hidden text, fixed metadata. Run its {@code main} once
 * (see the README) and commit the result.
 */
public final class SmokeTestPdfGenerator {

  static final int PAGES = 10;
  private static final int LINE_CHARS = 88;
  private static final float FONT_SIZE = 11f;
  private static final float LEADING = 14f;

  private static final String[] TOPICS = {
    "soil",
    "watering",
    "seeds",
    "compost",
    "weeding",
    "harvest",
    "shade",
    "tools",
    "paths",
    "fences"
  };

  private SmokeTestPdfGenerator() {}

  public static void main(String[] args) throws IOException {
    Path target =
        Path.of(args.length > 0 ? args[0] : "src/main/resources/mcp/ragcapstone-smoke-test.pdf");
    Files.createDirectories(target.getParent());
    try (PDDocument doc = new PDDocument()) {
      PDDocumentInformation info = doc.getDocumentInformation();
      info.setTitle("Smoke test sample");
      for (int page = 1; page <= PAGES; page++) {
        addPage(doc, pageText(page));
      }
      doc.save(target.toFile());
    }
  }

  static String pageText(int page) {
    String topic = TOPICS[page - 1];
    StringBuilder text = new StringBuilder("Sample page " + page + " about " + topic + ". ");
    for (int i = 1; i <= 14; i++) {
      text.append("The invented garden club notes that ")
          .append(topic)
          .append(" work on day ")
          .append(i)
          .append(" took ")
          .append(10 + page + i)
          .append(" minutes and the volunteers wrote the result in a shared notebook. ");
    }
    return text.toString();
  }

  private static void addPage(PDDocument doc, String text) throws IOException {
    PDPage page = new PDPage();
    doc.addPage(page);
    try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
      cs.beginText();
      cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), FONT_SIZE);
      cs.setLeading(LEADING);
      cs.newLineAtOffset(40, 750);
      for (String line : wrap(text)) {
        cs.showText(line);
        cs.newLine();
      }
      cs.endText();
    }
  }

  private static java.util.List<String> wrap(String text) {
    java.util.List<String> lines = new java.util.ArrayList<>();
    StringBuilder line = new StringBuilder();
    for (String word : text.split(" ")) {
      if (line.length() + word.length() + 1 > LINE_CHARS) {
        lines.add(line.toString());
        line.setLength(0);
      }
      if (line.length() > 0) {
        line.append(' ');
      }
      line.append(word);
    }
    lines.add(line.toString());
    return lines;
  }
}
