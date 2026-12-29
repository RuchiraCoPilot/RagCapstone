package com.ragcapstone.ingestion.screening;

/** Thrown while hidden text is being collected, as soon as its running total passes the limit. */
public class HiddenTextLimitExceededException extends RuntimeException {

  public HiddenTextLimitExceededException() {
    super("Hidden text limit exceeded");
  }
}
