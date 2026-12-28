package com.ragcapstone.ingestion.loading;

import org.xml.sax.SAXException;

/** Thrown while parsing when the extracted text passes the configured limit. */
class TextLimitExceededException extends SAXException {

  TextLimitExceededException() {
    super("Extracted text limit exceeded");
  }
}
