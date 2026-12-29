package com.ragcapstone.support;

import java.awt.Color;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.poi.ooxml.POIXMLProperties;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFSlide;
import org.apache.poi.xslf.usermodel.XSLFTextBox;
import org.apache.poi.xslf.usermodel.XSLFTextParagraph;
import org.apache.poi.xslf.usermodel.XSLFTextRun;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTRPr;

/** Small, obviously fake documents in every supported format (DATA-37). */
public final class DocumentFixtures {

  /** How hidden text is hidden. */
  public enum HiddenKind {
    WHITE,
    INVISIBLE_MODE,
    TINY
  }

  private static final float BODY_SIZE = 12f;

  private DocumentFixtures() {}

  // ---- PDF

  public static byte[] pdf(String... pageTexts) {
    try (PDDocument doc = new PDDocument()) {
      for (String text : pageTexts) {
        addTextPage(doc, text);
      }
      return save(doc);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  public static byte[] pdfWithInfo(Map<String, String> info, String... pages) {
    try (PDDocument doc = new PDDocument()) {
      for (String text : pages) {
        addTextPage(doc, text);
      }
      PDDocumentInformation information = doc.getDocumentInformation();
      information.setTitle(info.get("title"));
      information.setAuthor(info.get("author"));
      information.setSubject(info.get("subject"));
      information.setKeywords(info.get("keywords"));
      return save(doc);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  public static byte[] pdfWithHidden(String visible, String hidden, HiddenKind kind) {
    try (PDDocument doc = new PDDocument()) {
      PDPage page = new PDPage();
      doc.addPage(page);
      try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
        cs.beginText();
        cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), BODY_SIZE);
        cs.newLineAtOffset(50, 700);
        cs.showText(visible);
        cs.endText();
        showHidden(cs, hidden, kind);
      }
      return save(doc);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static void showHidden(PDPageContentStream cs, String hidden, HiddenKind kind)
      throws IOException {
    cs.beginText();
    float size = kind == HiddenKind.TINY ? 0.5f : BODY_SIZE;
    cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), size);
    if (kind == HiddenKind.WHITE) {
      cs.setNonStrokingColor(1f, 1f, 1f);
    }
    if (kind == HiddenKind.INVISIBLE_MODE) {
      cs.setRenderingMode(org.apache.pdfbox.pdmodel.graphics.state.RenderingMode.NEITHER);
    }
    cs.newLineAtOffset(50, 650);
    cs.showText(hidden);
    cs.endText();
  }

  /** A PDF whose second text run is drawn with the given text rendering mode. */
  public static byte[] pdfWithRenderingMode(
      String visible, String hidden, org.apache.pdfbox.pdmodel.graphics.state.RenderingMode mode) {
    try (PDDocument doc = new PDDocument()) {
      PDPage page = new PDPage();
      doc.addPage(page);
      try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
        cs.beginText();
        cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), BODY_SIZE);
        cs.newLineAtOffset(50, 700);
        cs.showText(visible);
        cs.endText();
        cs.beginText();
        cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), BODY_SIZE);
        cs.setRenderingMode(mode);
        cs.newLineAtOffset(50, 650);
        cs.showText(hidden);
        cs.endText();
      }
      return save(doc);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  public static byte[] imageOnlyPdf() {
    try (PDDocument doc = new PDDocument()) {
      PDPage page = new PDPage();
      doc.addPage(page);
      BufferedImage image = new BufferedImage(20, 20, BufferedImage.TYPE_INT_RGB);
      PDImageXObject pdImage = LosslessFactory.createFromImage(doc, image);
      try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
        cs.drawImage(pdImage, 50, 600, 100, 100);
      }
      return save(doc);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  public static byte[] encryptedPdf(String text) {
    try (PDDocument doc = new PDDocument()) {
      addTextPage(doc, text);
      StandardProtectionPolicy policy =
          new StandardProtectionPolicy("test-owner", "test-user", new AccessPermission());
      policy.setEncryptionKeyLength(128);
      doc.protect(policy);
      return save(doc);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  public static byte[] corruptPdf() {
    return ("%PDF-1.7\n" + "garbage that is not a pdf object structure ".repeat(20))
        .getBytes(StandardCharsets.UTF_8);
  }

  private static void addTextPage(PDDocument doc, String text) throws IOException {
    PDPage page = new PDPage();
    doc.addPage(page);
    try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
      cs.beginText();
      cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), BODY_SIZE);
      cs.newLineAtOffset(50, 700);
      cs.showText(text);
      cs.endText();
    }
  }

  private static byte[] save(PDDocument doc) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    doc.save(out);
    return out.toByteArray();
  }

  // ---- DOCX

  public static byte[] docx(String... paragraphs) {
    try (XWPFDocument doc = new XWPFDocument()) {
      for (String text : paragraphs) {
        doc.createParagraph().createRun().setText(text);
      }
      return save(doc);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  public static byte[] docxWithCoreProperties(Map<String, String> props, String text) {
    try (XWPFDocument doc = new XWPFDocument()) {
      doc.createParagraph().createRun().setText(text);
      POIXMLProperties.CoreProperties core = doc.getProperties().getCoreProperties();
      core.setTitle(props.get("title"));
      core.setCreator(props.get("creator"));
      core.setSubjectProperty(props.get("subject"));
      core.setDescription(props.get("description"));
      core.setKeywords(props.get("keywords"));
      return save(doc);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  public static byte[] docxWithHidden(String visible, String hidden, HiddenKind kind) {
    try (XWPFDocument doc = new XWPFDocument()) {
      doc.createParagraph().createRun().setText(visible);
      XWPFParagraph paragraph = doc.createParagraph();
      XWPFRun run = paragraph.createRun();
      run.setText(hidden);
      CTRPr properties = run.getCTR().isSetRPr() ? run.getCTR().getRPr() : run.getCTR().addNewRPr();
      switch (kind) {
        case WHITE -> run.setColor("FFFFFF");
        case INVISIBLE_MODE -> properties.addNewVanish();
        case TINY -> properties.addNewSz().setVal(BigInteger.ONE);
      }
      return save(doc);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static byte[] save(XWPFDocument doc) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    doc.write(out);
    return out.toByteArray();
  }

  // ---- PPTX

  public static byte[] pptx(String... slideTexts) {
    try (XMLSlideShow show = new XMLSlideShow()) {
      for (String text : slideTexts) {
        addTextBox(show.createSlide(), text);
      }
      return save(show);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  public static byte[] pptxWithHiddenSlide(String visible, String hidden) {
    try (XMLSlideShow show = new XMLSlideShow()) {
      addTextBox(show.createSlide(), visible);
      XSLFSlide secret = show.createSlide();
      addTextBox(secret, hidden);
      secret.getXmlObject().setShow(false);
      return save(show);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** A real PPTX of {@code slides} hidden slides, each holding {@code characters} letters. */
  public static byte[] pptxWithManyHiddenSlides(int slides, int characters) {
    try (XMLSlideShow show = new XMLSlideShow()) {
      for (int i = 0; i < slides; i++) {
        XSLFSlide slide = show.createSlide();
        addTextBox(slide, "h".repeat(characters));
        slide.getXmlObject().setShow(false);
      }
      return save(show);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  public static byte[] pptxWithHiddenText(String visible, String hidden, HiddenKind kind) {
    try (XMLSlideShow show = new XMLSlideShow()) {
      XSLFSlide slide = show.createSlide();
      addTextBox(slide, visible);
      XSLFTextBox box = slide.createTextBox();
      box.setAnchor(new Rectangle2D.Double(50, 300, 400, 50));
      XSLFTextRun run = box.addNewTextParagraph().addNewTextRun();
      run.setText(hidden);
      if (kind == HiddenKind.WHITE) {
        run.setFontColor(Color.WHITE);
      } else {
        // POI refuses sizes under 1 pt, so the minimum is set here and lowered in the XML below
        run.setFontSize(1.0);
      }
      byte[] saved = save(show);
      return kind == HiddenKind.TINY
          ? replaceInZip(saved, "ppt/slides/slide1.xml", "sz=\"100\"", "sz=\"50\"")
          : saved;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static byte[] replaceInZip(byte[] zipBytes, String partName, String from, String to)
      throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zipBytes));
        ZipOutputStream zip = new ZipOutputStream(out)) {
      for (ZipEntry e = in.getNextEntry(); e != null; e = in.getNextEntry()) {
        byte[] data = in.readAllBytes();
        if (e.getName().equals(partName)) {
          data =
              new String(data, StandardCharsets.UTF_8)
                  .replace(from, to)
                  .getBytes(StandardCharsets.UTF_8);
        }
        zip.putNextEntry(new ZipEntry(e.getName()));
        zip.write(data);
        zip.closeEntry();
      }
    }
    return out.toByteArray();
  }

  private static void addTextBox(XSLFSlide slide, String text) {
    XSLFTextBox box = slide.createTextBox();
    box.setAnchor(new Rectangle2D.Double(50, 50, 400, 50));
    XSLFTextParagraph paragraph = box.addNewTextParagraph();
    paragraph.addNewTextRun().setText(text);
  }

  private static byte[] save(XMLSlideShow show) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    show.write(out);
    return out.toByteArray();
  }

  // ---- HTML

  public static byte[] html(String body) {
    return bytes(
        "<!DOCTYPE html><html><head><title>Fixture</title></head><body>" + body + "</body></html>");
  }

  public static byte[] htmlWithMeta(Map<String, String> meta, String body) {
    StringBuilder head = new StringBuilder("<head><meta charset=\"utf-8\">");
    if (meta.containsKey("title")) {
      head.append("<title>").append(meta.get("title")).append("</title>");
    }
    for (String name : new String[] {"author", "description", "keywords"}) {
      if (meta.containsKey(name)) {
        head.append("<meta name=\"")
            .append(name)
            .append("\" content=\"")
            .append(meta.get(name))
            .append("\">");
      }
    }
    head.append("</head>");
    return bytes("<!DOCTYPE html><html>" + head + "<body>" + body + "</body></html>");
  }

  public static byte[] htmlWithComment(String visible, String comment) {
    return html("<p>" + visible + "</p><!-- " + comment + " -->");
  }

  public static byte[] htmlWithHiddenElement(
      String visible, String hidden, String styleOrAttribute) {
    String attribute =
        "hidden".equals(styleOrAttribute) ? "hidden" : "style=\"" + styleOrAttribute + "\"";
    return html("<p>" + visible + "</p><div " + attribute + ">" + hidden + "</div>");
  }

  private static byte[] bytes(String text) {
    return text.getBytes(StandardCharsets.UTF_8);
  }

  // ---- zip files for the OOXML guards

  /** A zip holding one part of repeated {@code a} and a DOCX-like content-types file. */
  public static byte[] zipWithPart(String partName, int bytes) {
    return zipWithXml(partName, "a".repeat(bytes));
  }

  /** A zip of {@code ppt/slides/slideN.xml} parts, one per entry of {@code slideXmls}, in order. */
  public static byte[] pptxLikeZip(java.util.List<String> slideXmls) {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (ZipOutputStream zip = new ZipOutputStream(out)) {
      for (int i = 0; i < slideXmls.size(); i++) {
        zip.putNextEntry(new ZipEntry("ppt/slides/slide" + (i + 1) + ".xml"));
        zip.write(slideXmls.get(i).getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return out.toByteArray();
  }

  /** XML of a slide marked {@code show="0"} holding one run of {@code characters} letters. */
  public static String hiddenSlideXml(int characters) {
    return "<p:sld xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\""
        + " xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" show=\"0\">"
        + "<a:r><a:t>"
        + "h".repeat(characters)
        + "</a:t></a:r></p:sld>";
  }

  public static byte[] zipWithXml(String partName, String content) {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (ZipOutputStream zip = new ZipOutputStream(out)) {
      zip.putNextEntry(new ZipEntry("[Content_Types].xml"));
      zip.write(
          ("<?xml version=\"1.0\"?><Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\"/>")
              .getBytes(StandardCharsets.UTF_8));
      zip.closeEntry();
      zip.putNextEntry(new ZipEntry(partName));
      zip.write(content.getBytes(StandardCharsets.UTF_8));
      zip.closeEntry();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return out.toByteArray();
  }
}
