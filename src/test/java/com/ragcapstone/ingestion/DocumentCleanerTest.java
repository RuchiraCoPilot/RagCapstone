package com.ragcapstone.ingestion;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragcapstone.ingestion.chunking.CleanedDocument;
import com.ragcapstone.ingestion.loading.LoadedDocument;
import com.ragcapstone.ingestion.redaction.SensitiveDataRedactor;
import com.ragcapstone.ingestion.screening.HiddenTextFindings;
import com.ragcapstone.ingestion.text.TextNormalizer;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class DocumentCleanerTest {

  private final DocumentCleaner cleaner =
      new DocumentCleaner(new TextNormalizer(), new SensitiveDataRedactor());

  private static LoadedDocument pdf(String... pages) {
    return new LoadedDocument(
        UUID.randomUUID(),
        "a.pdf",
        "abc",
        "application/pdf",
        true,
        List.of(pages),
        Map.of(),
        HiddenTextFindings.NONE);
  }

  @Test
  void blankPagesAreSkippedButPageNumbersKeepTheirPosition() {
    DocumentCleaner.Cleaned cleaned = cleaner.clean(pdf("first page", "  \n ", "third page"));
    CleanedDocument doc = cleaned.document();
    assertThat(doc.text()).isEqualTo("first page\nthird page");
    assertThat(doc.pageStarts())
        .containsExactly(new CleanedDocument.PageStart(1, 0), new CleanedDocument.PageStart(3, 11));
  }

  @Test
  void redactionCountsAndInvisibleCharactersAreSummedAcrossPages() {
    DocumentCleaner.Cleaned cleaned =
        cleaner.clean(pdf("mail a@example.com\u200B", "mail b@example.com\u200B\u200B"));
    assertThat(cleaned.redactions().countsByType()).isEqualTo(Map.of("EMAIL", 2));
    assertThat(cleaned.invisibleCharactersRemoved()).isEqualTo(3);
  }

  @Test
  void aPageThatBecomesBlankAfterCleaningIsSkipped() {
    DocumentCleaner.Cleaned cleaned = cleaner.clean(pdf("\u200B\u200B", "real text"));
    assertThat(cleaned.document().text()).isEqualTo("real text");
    assertThat(cleaned.document().pageStarts())
        .containsExactly(new CleanedDocument.PageStart(2, 0));
  }
}
