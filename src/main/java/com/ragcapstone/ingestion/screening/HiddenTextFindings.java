package com.ragcapstone.ingestion.screening;

import java.util.List;

/** Text found in places a human reader would not see it, one entry per hidden run or comment. */
public record HiddenTextFindings(List<String> hiddenTexts) {

  public static final HiddenTextFindings NONE = new HiddenTextFindings(List.of());

  public HiddenTextFindings {
    hiddenTexts = List.copyOf(hiddenTexts);
  }

  public boolean found() {
    return !hiddenTexts.isEmpty();
  }
}
