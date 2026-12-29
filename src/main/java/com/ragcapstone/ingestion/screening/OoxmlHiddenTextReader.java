package com.ragcapstone.ingestion.screening;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/**
 * Finds hidden text in the XML parts of DOCX and PPTX files: runs that vanish, are white or are
 * tiny, and hidden slides. A part that is too large or is not valid XML throws {@link IOException}:
 * fail closed.
 */
final class OoxmlHiddenTextReader {

  private static final int TINY_DOCX_HALF_POINTS = 2;
  private static final int TINY_PPTX_HUNDREDTHS = 100;

  private final int maxPartBytes;

  OoxmlHiddenTextReader(int maxPartBytes) {
    this.maxPartBytes = maxPartBytes;
  }

  List<String> detect(byte[] content, boolean isDocx, HiddenTextBudget budget) throws IOException {
    List<String> hidden = new ArrayList<>();
    try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(content))) {
      for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
        if (isDocx ? isDocxPart(entry.getName()) : isPptxPart(entry.getName())) {
          byte[] part = readBounded(zip);
          hidden.addAll(isDocx ? hiddenInWordPart(part, budget) : hiddenInSlide(part, budget));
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

  /** Feeds every XML event of the part, with its reader positioned on it, to the handler. */
  private static void walk(byte[] xml, Consumer<XMLStreamReader> handler) throws IOException {
    try {
      XMLInputFactory factory = XMLInputFactory.newFactory();
      factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
      factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
      XMLStreamReader reader = factory.createXMLStreamReader(new ByteArrayInputStream(xml));
      while (reader.hasNext()) {
        reader.next();
        handler.accept(reader);
      }
    } catch (XMLStreamException e) {
      throw new IOException("A document part is not valid XML");
    }
  }

  private static String attribute(XMLStreamReader reader, String localName) {
    for (int i = 0; i < reader.getAttributeCount(); i++) {
      if (reader.getAttributeLocalName(i).equals(localName)) {
        return reader.getAttributeValue(i);
      }
    }
    return null;
  }

  private static boolean isBelow(String value, int limit) {
    try {
      return value != null && Integer.parseInt(value.trim()) < limit;
    } catch (NumberFormatException e) {
      return false;
    }
  }

  private static boolean isWhite(String value) {
    return "FFFFFF".equalsIgnoreCase(value);
  }

  // ---- DOCX

  /** Runs ({@code w:r}) whose properties vanish, are white, or are under one point. */
  private static List<String> hiddenInWordPart(byte[] xml, HiddenTextBudget budget)
      throws IOException {
    WordRuns runs = new WordRuns(budget);
    walk(xml, runs);
    return runs.hidden;
  }

  private static boolean isHidingWordProperty(XMLStreamReader reader, String name) {
    String value = attribute(reader, "val");
    return switch (name) {
      case "vanish", "specVanish" -> !("0".equals(value) || "false".equalsIgnoreCase(value));
      case "color" -> isWhite(value);
      case "sz" -> isBelow(value, TINY_DOCX_HALF_POINTS);
      default -> false;
    };
  }

  /** Collects the text of every hidden {@code w:r} run. */
  private static final class WordRuns implements Consumer<XMLStreamReader> {

    final List<String> hidden = new ArrayList<>();
    private final HiddenTextBudget budget;
    private final StringBuilder text = new StringBuilder();
    private boolean inRun;
    private boolean runHidden;
    private boolean inText;

    WordRuns(HiddenTextBudget budget) {
      this.budget = budget;
    }

    @Override
    public void accept(XMLStreamReader reader) {
      switch (reader.getEventType()) {
        case XMLStreamConstants.START_ELEMENT -> start(reader);
        case XMLStreamConstants.CHARACTERS -> {
          if (inRun && inText) {
            text.append(reader.getText());
          }
        }
        case XMLStreamConstants.END_ELEMENT -> end(reader.getLocalName());
        default -> {}
      }
    }

    private void start(XMLStreamReader reader) {
      String name = reader.getLocalName();
      if (name.equals("r")) {
        inRun = true;
        runHidden = false;
        text.setLength(0);
      } else if (inRun) {
        runHidden |= isHidingWordProperty(reader, name);
        inText = name.equals("t");
      }
    }

    private void end(String name) {
      inText = false;
      if (name.equals("r")) {
        inRun = false;
        if (runHidden && !text.toString().isBlank()) {
          budget.spend(text.length());
          hidden.add(text.toString());
        }
      }
    }
  }

  // ---- PPTX

  /** A slide with {@code show="0"} is hidden whole; otherwise runs that are white or tiny. */
  private static List<String> hiddenInSlide(byte[] xml, HiddenTextBudget budget)
      throws IOException {
    SlideRuns slide = new SlideRuns(budget);
    walk(xml, slide);
    return slide.result();
  }

  /** Collects hidden runs of one slide, and all its text in case the slide itself is hidden. */
  private static final class SlideRuns implements Consumer<XMLStreamReader> {

    private final HiddenTextBudget budget;
    private final List<String> hiddenRuns = new ArrayList<>();
    private final StringBuilder slideText = new StringBuilder();
    private final StringBuilder runText = new StringBuilder();
    private boolean slideHidden;
    private boolean inRun;
    private boolean runHidden;
    private boolean inText;

    SlideRuns(HiddenTextBudget budget) {
      this.budget = budget;
    }

    @Override
    public void accept(XMLStreamReader reader) {
      switch (reader.getEventType()) {
        case XMLStreamConstants.START_ELEMENT -> start(reader);
        case XMLStreamConstants.CHARACTERS -> {
          if (inText) {
            collect(reader.getText());
          }
        }
        case XMLStreamConstants.END_ELEMENT -> end(reader.getLocalName());
        default -> {}
      }
    }

    /** A hidden slide keeps all its text (counted as it builds up); a visible one, only runs. */
    private void collect(String text) {
      if (slideHidden) {
        budget.spend(text.length());
        slideText.append(text).append(' ');
      } else {
        runText.append(text);
      }
    }

    private void start(XMLStreamReader reader) {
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
        runHidden |= isWhite(attribute(reader, "val"));
      }
      inText = name.equals("t");
    }

    private void end(String name) {
      inText = false;
      if (name.equals("r")) {
        inRun = false;
        if (runHidden && !runText.toString().isBlank()) {
          budget.spend(runText.length());
          hiddenRuns.add(runText.toString());
        }
      }
    }

    List<String> result() {
      if (slideHidden) {
        return slideText.toString().isBlank() ? List.of() : List.of(slideText.toString().strip());
      }
      return hiddenRuns;
    }
  }
}
