package com.ragcapstone.ingestion.screening;

import static com.ragcapstone.ingestion.loading.SupportedMediaTypes.DOCX;
import static com.ragcapstone.ingestion.loading.SupportedMediaTypes.HTML;
import static com.ragcapstone.ingestion.loading.SupportedMediaTypes.PDF;
import static com.ragcapstone.ingestion.loading.SupportedMediaTypes.PPTX;
import static com.ragcapstone.ingestion.loading.SupportedMediaTypes.XHTML;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.contentstream.operator.color.SetNonStrokingColor;
import org.apache.pdfbox.contentstream.operator.color.SetNonStrokingColorN;
import org.apache.pdfbox.contentstream.operator.color.SetNonStrokingColorSpace;
import org.apache.pdfbox.contentstream.operator.color.SetNonStrokingDeviceCMYKColor;
import org.apache.pdfbox.contentstream.operator.color.SetNonStrokingDeviceGrayColor;
import org.apache.pdfbox.contentstream.operator.color.SetNonStrokingDeviceRGBColor;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.graphics.state.PDGraphicsState;
import org.apache.pdfbox.pdmodel.graphics.state.RenderingMode;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Comment;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.springframework.stereotype.Component;

/**
 * Finds text a human reader would not see: white, tiny or invisible text in PDF, DOCX and PPTX,
 * hidden slides, and comments or hidden elements in HTML. A file that cannot be inspected fully
 * (oversized or malformed XML part, unreadable zip) throws {@link IOException}: fail closed.
 */
@Component
public class HiddenTextDetector {

  private static final int DEFAULT_MAX_PART_BYTES = 20 * 1024 * 1024;
  private static final double TINY_PDF_POINTS = 1.0;
  private static final int WHITE_RGB = 0xFFFFFF;
  private static final int TINY_DOCX_HALF_POINTS = 2;
  private static final int TINY_PPTX_HUNDREDTHS = 100;
  private static final Pattern HIDING_STYLE = Pattern.compile("display:none|visibility:hidden");

  private final int maxPartBytes;

  public HiddenTextDetector() {
    this(DEFAULT_MAX_PART_BYTES);
  }

  HiddenTextDetector(int maxPartBytes) {
    this.maxPartBytes = maxPartBytes;
  }

  public HiddenTextFindings detect(byte[] content, String mediaType) throws IOException {
    List<String> hidden =
        switch (mediaType) {
          case PDF -> detectPdf(content);
          case DOCX -> detectOoxml(content, true);
          case PPTX -> detectOoxml(content, false);
          case HTML, XHTML -> detectHtml(content);
          default -> List.of();
        };
    return hidden.isEmpty() ? HiddenTextFindings.NONE : new HiddenTextFindings(hidden);
  }

  // ---- HTML

  private static List<String> detectHtml(byte[] content) throws IOException {
    Document doc = Jsoup.parse(new ByteArrayInputStream(content), null, "");
    List<String> hidden = new ArrayList<>();
    doc.traverse((node, depth) -> {
      if (node instanceof Comment comment && !comment.getData().isBlank()) {
        hidden.add(comment.getData().strip());
      }
    });
    for (Element element : doc.getAllElements()) {
      if (isHiddenElement(element) && !element.text().isBlank()) {
        hidden.add(element.text());
      }
    }
    return hidden;
  }

  private static boolean isHiddenElement(Element element) {
    String style = element.attr("style").toLowerCase().replaceAll("\\s+", "");
    return element.hasAttr("hidden") || HIDING_STYLE.matcher(style).find();
  }

  // ---- PDF

  private static List<String> detectPdf(byte[] content) throws IOException {
    try (PDDocument document = Loader.loadPDF(content)) {
      HiddenPdfStripper stripper = new HiddenPdfStripper();
      stripper.getText(document);
      return stripper.hiddenByPage();
    }
  }

  /** Reads every glyph's drawing state; the stripper's own text output is discarded. */
  private static final class HiddenPdfStripper extends PDFTextStripper {

    private final Map<Integer, StringBuilder> hidden = new TreeMap<>();

    HiddenPdfStripper() throws IOException {
      super();
      // The stripper does not track fill colour by itself; add the operators that set it.
      addOperator(new SetNonStrokingColor(this));
      addOperator(new SetNonStrokingColorN(this));
      addOperator(new SetNonStrokingColorSpace(this));
      addOperator(new SetNonStrokingDeviceGrayColor(this));
      addOperator(new SetNonStrokingDeviceRGBColor(this));
      addOperator(new SetNonStrokingDeviceCMYKColor(this));
    }

    @Override
    protected void processTextPosition(TextPosition text) {
      if (isHidden(text)) {
        hidden
            .computeIfAbsent(getCurrentPageNo(), p -> new StringBuilder())
            .append(text.getUnicode());
      }
    }

    private boolean isHidden(TextPosition text) {
      PDGraphicsState state = getGraphicsState();
      if (text.getFontSizeInPt() < TINY_PDF_POINTS
          || state.getTextState().getRenderingMode() == RenderingMode.NEITHER) {
        return true;
      }
      try {
        return (state.getNonStrokingColor().toRGB() & WHITE_RGB) == WHITE_RGB;
      } catch (IOException e) {
        return false;
      }
    }

    List<String> hiddenByPage() {
      return hidden.values().stream()
          .map(StringBuilder::toString)
          .filter(t -> !t.isBlank())
          .toList();
    }
  }

  // ---- DOCX and PPTX

  private List<String> detectOoxml(byte[] content, boolean isDocx) throws IOException {
    List<String> hidden = new ArrayList<>();
    try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(content))) {
      for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
        if (isDocx ? isDocxPart(entry.getName()) : isPptxPart(entry.getName())) {
          byte[] part = readBounded(zip);
          hidden.addAll(isDocx ? hiddenInWordPart(part) : hiddenInSlide(part));
        }
      }
    }
    return hidden;
  }

  private static boolean isDocxPart(String name) {
    return name.equals("word/document.xml")
        || name.equals("word/footnotes.xml")
        || name.matches("word/(header|footer)[^/]*\\.xml");
  }

  private static boolean isPptxPart(String name) {
    return name.matches("ppt/slides/slide[^/]*\\.xml");
  }

  private byte[] readBounded(InputStream in) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    byte[] buffer = new byte[8192];
    int read;
    while ((read = in.read(buffer)) != -1) {
      if (out.size() + read > maxPartBytes) {
        throw new IOException("A document part is larger than the allowed size");
      }
      out.write(buffer, 0, read);
    }
    return out.toByteArray();
  }

  private static XMLStreamReader reader(byte[] xml) throws XMLStreamException {
    XMLInputFactory factory = XMLInputFactory.newFactory();
    factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
    factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
    return factory.createXMLStreamReader(new ByteArrayInputStream(xml));
  }

  private static String attribute(XMLStreamReader reader, String localName) {
    for (int i = 0; i < reader.getAttributeCount(); i++) {
      if (reader.getAttributeLocalName(i).equals(localName)) {
        return reader.getAttributeValue(i);
      }
    }
    return null;
  }

  /** Runs ({@code w:r}) whose properties vanish, are white, or are under one point. */
  private static List<String> hiddenInWordPart(byte[] xml) throws IOException {
    List<String> hidden = new ArrayList<>();
    try {
      XMLStreamReader reader = reader(xml);
      boolean inRun = false;
      boolean runHidden = false;
      boolean inText = false;
      StringBuilder text = new StringBuilder();
      while (reader.hasNext()) {
        int event = reader.next();
        if (event == XMLStreamReader.START_ELEMENT) {
          String name = reader.getLocalName();
          if (name.equals("r")) {
            inRun = true;
            runHidden = false;
            text.setLength(0);
          } else if (inRun) {
            runHidden |= isHidingWordProperty(reader, name);
            inText = name.equals("t");
          }
        } else if (event == XMLStreamReader.CHARACTERS && inRun && inText) {
          text.append(reader.getText());
        } else if (event == XMLStreamReader.END_ELEMENT) {
          inText = false;
          if (reader.getLocalName().equals("r")) {
            inRun = false;
            if (runHidden && !text.toString().isBlank()) {
              hidden.add(text.toString());
            }
          }
        }
      }
    } catch (XMLStreamException e) {
      throw new IOException("A document part is not valid XML");
    }
    return hidden;
  }

  private static boolean isHidingWordProperty(XMLStreamReader reader, String name) {
    String value = attribute(reader, "val");
    return switch (name) {
      case "vanish", "specVanish" -> !("0".equals(value) || "false".equalsIgnoreCase(value));
      case "color" -> "FFFFFF".equalsIgnoreCase(value);
      case "sz" -> isBelow(value, TINY_DOCX_HALF_POINTS);
      default -> false;
    };
  }

  private static boolean isBelow(String value, int limit) {
    try {
      return value != null && Integer.parseInt(value.trim()) < limit;
    } catch (NumberFormatException e) {
      return false;
    }
  }

  /** A slide with {@code show="0"} is hidden whole; otherwise runs that are white or tiny. */
  private static List<String> hiddenInSlide(byte[] xml) throws IOException {
    List<String> hiddenRuns = new ArrayList<>();
    StringBuilder slideText = new StringBuilder();
    boolean slideHidden = false;
    try {
      XMLStreamReader reader = reader(xml);
      boolean inRun = false;
      boolean runHidden = false;
      boolean inText = false;
      StringBuilder runText = new StringBuilder();
      while (reader.hasNext()) {
        int event = reader.next();
        if (event == XMLStreamReader.START_ELEMENT) {
          String name = reader.getLocalName();
          if (name.equals("sld")) {
            String show = attribute(reader, "show");
            slideHidden = "0".equals(show) || "false".equalsIgnoreCase(show);
          } else if (name.equals("r")) {
            inRun = true;
            runHidden = false;
            runText.setLength(0);
          } else if (inRun && name.equals("rPr")) {
            runHidden |= isBelow(attribute(reader, "sz"), TINY_PPTX_HUNDREDTHS);
          } else if (inRun && name.equals("srgbClr")) {
            runHidden |= "FFFFFF".equalsIgnoreCase(attribute(reader, "val"));
          }
          inText = name.equals("t");
        } else if (event == XMLStreamReader.CHARACTERS && inText) {
          runText.append(reader.getText());
          slideText.append(reader.getText()).append(' ');
        } else if (event == XMLStreamReader.END_ELEMENT) {
          inText = false;
          if (reader.getLocalName().equals("r")) {
            inRun = false;
            if (runHidden && !runText.toString().isBlank()) {
              hiddenRuns.add(runText.toString());
            }
          }
        }
      }
    } catch (XMLStreamException e) {
      throw new IOException("A document part is not valid XML");
    }
    if (slideHidden) {
      return slideText.toString().isBlank() ? List.of() : List.of(slideText.toString().strip());
    }
    return hiddenRuns;
  }
}
