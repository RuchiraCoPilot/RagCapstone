package com.ragcapstone.ingestion.loading;

import java.util.ArrayList;
import java.util.List;
import org.xml.sax.Attributes;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

/**
 * Collects the text inside {@code <body>}. Each {@code <div class="page">} (Tika's PDF page marker)
 * starts a new segment. Stops the parse by throwing once the total passes the limit.
 */
class PageTrackingContentHandler extends DefaultHandler {

  private final int maxCharacters;
  private final List<StringBuilder> segments = new ArrayList<>();
  private boolean inBody;
  private boolean pageSeen;
  private int total;

  PageTrackingContentHandler(int maxCharacters) {
    this.maxCharacters = maxCharacters;
  }

  List<String> pages() {
    return segments.isEmpty()
        ? List.of("")
        : segments.stream().map(StringBuilder::toString).toList();
  }

  @Override
  public void startElement(String uri, String localName, String qName, Attributes attributes) {
    String name = localName == null || localName.isEmpty() ? qName : localName;
    if ("body".equals(name)) {
      inBody = true;
      segments.add(new StringBuilder());
    } else if (inBody && "div".equals(name) && "page".equals(attributes.getValue("class"))) {
      startPage();
    }
  }

  private void startPage() {
    boolean reuseInitialSegment = !pageSeen && segments.get(0).isEmpty();
    pageSeen = true;
    if (!reuseInitialSegment) {
      segments.add(new StringBuilder());
    }
  }

  @Override
  public void endElement(String uri, String localName, String qName) {
    String name = localName == null || localName.isEmpty() ? qName : localName;
    if ("body".equals(name)) {
      inBody = false;
    }
  }

  @Override
  public void characters(char[] ch, int start, int length) throws SAXException {
    append(ch, start, length);
  }

  @Override
  public void ignorableWhitespace(char[] ch, int start, int length) throws SAXException {
    append(ch, start, length);
  }

  private void append(char[] ch, int start, int length) throws SAXException {
    if (!inBody) {
      return;
    }
    total += length;
    if (total > maxCharacters) {
      throw new TextLimitExceededException();
    }
    segments.get(segments.size() - 1).append(ch, start, length);
  }
}
