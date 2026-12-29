package com.ragcapstone.ingestion.loading;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.AttributesImpl;

class PageTrackingContentHandlerTest {

  private static AttributesImpl pageClass() {
    AttributesImpl attributes = new AttributesImpl();
    attributes.addAttribute("", "class", "class", "CDATA", "page");
    return attributes;
  }

  private static void start(PageTrackingContentHandler h, String name, AttributesImpl atts)
      throws SAXException {
    h.startElement("", name, name, atts);
  }

  private static void text(PageTrackingContentHandler h, String text) throws SAXException {
    h.characters(text.toCharArray(), 0, text.length());
  }

  @Test
  void textOutsideBodyIsIgnored() throws SAXException {
    PageTrackingContentHandler h = new PageTrackingContentHandler(1000);
    start(h, "html", new AttributesImpl());
    start(h, "head", new AttributesImpl());
    start(h, "title", new AttributesImpl());
    text(h, "Head title");
    h.endElement("", "title", "title");
    h.endElement("", "head", "head");
    start(h, "body", new AttributesImpl());
    text(h, "Body text");
    h.endElement("", "body", "body");
    assertThat(h.pages()).containsExactly("Body text");
  }

  @Test
  void pageDivsStartNewSegments() throws SAXException {
    PageTrackingContentHandler h = new PageTrackingContentHandler(1000);
    start(h, "body", new AttributesImpl());
    start(h, "div", pageClass());
    text(h, "one");
    h.endElement("", "div", "div");
    start(h, "div", pageClass());
    text(h, "two");
    h.endElement("", "div", "div");
    start(h, "div", pageClass());
    h.endElement("", "div", "div");
    h.endElement("", "body", "body");
    assertThat(h.pages()).containsExactly("one", "two", "");
  }

  @Test
  void nonPdfContentIsOneSegment() throws SAXException {
    PageTrackingContentHandler h = new PageTrackingContentHandler(1000);
    start(h, "body", new AttributesImpl());
    start(h, "p", new AttributesImpl());
    text(h, "alpha");
    h.endElement("", "p", "p");
    start(h, "div", new AttributesImpl());
    text(h, "beta");
    h.endElement("", "div", "div");
    h.endElement("", "body", "body");
    assertThat(h.pages()).hasSize(1);
    assertThat(h.pages().get(0)).contains("alpha").contains("beta");
  }

  @Test
  void exceedingTheLimitThrows() throws SAXException {
    PageTrackingContentHandler h = new PageTrackingContentHandler(10);
    start(h, "body", new AttributesImpl());
    text(h, "0123456789");
    assertThatThrownBy(() -> text(h, "x")).isInstanceOf(TextLimitExceededException.class);
  }

  @Test
  void newlinesFromIgnorableWhitespaceAreKept() throws SAXException {
    PageTrackingContentHandler h = new PageTrackingContentHandler(1000);
    start(h, "body", new AttributesImpl());
    text(h, "first");
    h.ignorableWhitespace("\n".toCharArray(), 0, 1);
    text(h, "second");
    h.endElement("", "body", "body");
    assertThat(h.pages()).isEqualTo(List.of("first\nsecond"));
  }
}
