package com.ragcapstone.ingestion.screening;

import static com.ragcapstone.ingestion.loading.SupportedMediaTypes.DOCX;
import static com.ragcapstone.ingestion.loading.SupportedMediaTypes.HTML;
import static com.ragcapstone.ingestion.loading.SupportedMediaTypes.PDF;
import static com.ragcapstone.ingestion.loading.SupportedMediaTypes.PPTX;
import static com.ragcapstone.ingestion.loading.SupportedMediaTypes.XHTML;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;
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
  private static final Pattern HIDING_STYLE = Pattern.compile("display:none|visibility:hidden");

  private final OoxmlHiddenTextReader ooxml;

  public HiddenTextDetector() {
    this(DEFAULT_MAX_PART_BYTES);
  }

  HiddenTextDetector(int maxPartBytes) {
    this.ooxml = new OoxmlHiddenTextReader(maxPartBytes);
  }

  /**
   * Finds hidden text, counting its characters as they are collected; passing {@code maxCharacters}
   * stops the work with a {@link HiddenTextLimitExceededException}.
   */
  public HiddenTextFindings detect(byte[] content, String mediaType, long maxCharacters)
      throws IOException {
    HiddenTextBudget budget = new HiddenTextBudget(maxCharacters);
    List<String> hidden =
        switch (mediaType) {
          case PDF -> detectPdf(content, budget);
          case DOCX -> ooxml.detect(content, true, budget);
          case PPTX -> ooxml.detect(content, false, budget);
          case HTML, XHTML -> detectHtml(content, budget);
          default -> List.of();
        };
    return hidden.isEmpty() ? HiddenTextFindings.NONE : new HiddenTextFindings(hidden);
  }

  // ---- HTML

  private static List<String> detectHtml(byte[] content, HiddenTextBudget budget)
      throws IOException {
    Document doc = Jsoup.parse(new ByteArrayInputStream(content), null, "");
    List<String> hidden = new ArrayList<>();
    doc.traverse((node, depth) -> {
      if (node instanceof Comment comment && !comment.getData().isBlank()) {
        budget.spend(comment.getData().strip().length());
        hidden.add(comment.getData().strip());
      }
    });
    for (Element element : doc.getAllElements()) {
      if (isHiddenElement(element) && !element.text().isBlank()) {
        budget.spend(element.text().length());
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

  private static List<String> detectPdf(byte[] content, HiddenTextBudget budget)
      throws IOException {
    try (PDDocument document = Loader.loadPDF(content)) {
      HiddenPdfStripper stripper = new HiddenPdfStripper(budget);
      stripper.getText(document);
      return stripper.hiddenByPage();
    }
  }

  /** Reads every glyph's drawing state; the stripper's own text output is discarded. */
  private static final class HiddenPdfStripper extends PDFTextStripper {

    private final Map<Integer, StringBuilder> hidden = new TreeMap<>();
    private final HiddenTextBudget budget;

    HiddenPdfStripper(HiddenTextBudget budget) throws IOException {
      super();
      this.budget = budget;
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
        budget.spend(text.getUnicode().length());
        hidden
            .computeIfAbsent(getCurrentPageNo(), p -> new StringBuilder())
            .append(text.getUnicode());
      }
    }

    private boolean isHidden(TextPosition text) {
      PDGraphicsState state = getGraphicsState();
      if (text.getFontSizeInPt() < TINY_PDF_POINTS
          || !drawsAnything(state.getTextState().getRenderingMode())) {
        return true;
      }
      try {
        return (state.getNonStrokingColor().toRGB() & WHITE_RGB) == WHITE_RGB;
      } catch (IOException e) {
        return false;
      }
    }

    /** Modes that neither fill nor stroke (3 and 7) draw nothing a reader could see. */
    private static boolean drawsAnything(RenderingMode mode) {
      return mode.isFill() || mode.isStroke();
    }

    List<String> hiddenByPage() {
      return hidden.values().stream()
          .map(StringBuilder::toString)
          .filter(t -> !t.isBlank())
          .toList();
    }
  }
}
