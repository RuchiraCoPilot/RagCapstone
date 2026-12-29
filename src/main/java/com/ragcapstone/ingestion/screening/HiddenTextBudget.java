package com.ragcapstone.ingestion.screening;

/**
 * Running total of the hidden characters collected from one document. Every collector spends from
 * it as text builds up, so memory stays near the limit instead of the document's size.
 */
final class HiddenTextBudget {

  private final long limit;
  private long spent;

  HiddenTextBudget(long limit) {
    this.limit = limit;
  }

  /** Counts {@code characters} more; throws as soon as the total passes the limit. */
  void spend(long characters) {
    spent += characters;
    if (spent > limit) {
      throw new HiddenTextLimitExceededException();
    }
  }
}
