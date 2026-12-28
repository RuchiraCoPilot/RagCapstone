package com.ragcapstone.ingestion;

import com.ragcapstone.ingestion.chunking.CleanedDocument;
import com.ragcapstone.ingestion.loading.LoadedDocument;
import com.ragcapstone.ingestion.redaction.RedactionResult;
import com.ragcapstone.ingestion.redaction.SensitiveDataRedactor;
import com.ragcapstone.ingestion.text.NormalizedText;
import com.ragcapstone.ingestion.text.TextNormalizer;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Cleans a loaded document page by page (normalize, then redact) and joins the non-blank pages with
 * one newline. Redaction happens here, before anything is chunked or screened.
 */
@Component
class DocumentCleaner {

  /** The cleaned document plus what cleaning changed. */
  record Cleaned(
      CleanedDocument document, RedactionSummary redactions, int invisibleCharactersRemoved) {}

  private final TextNormalizer normalizer;
  private final SensitiveDataRedactor redactor;

  DocumentCleaner(TextNormalizer normalizer, SensitiveDataRedactor redactor) {
    this.normalizer = normalizer;
    this.redactor = redactor;
  }

  Cleaned clean(LoadedDocument loaded) {
    StringBuilder text = new StringBuilder();
    List<CleanedDocument.PageStart> pageStarts = new ArrayList<>();
    List<RedactionResult> redactions = new ArrayList<>();
    int removed = 0;
    List<String> pages = loaded.pages();
    for (int i = 0; i < pages.size(); i++) {
      NormalizedText normalized = normalizer.normalize(pages.get(i));
      removed += normalized.removedCount();
      RedactionResult redacted = redactor.redact(normalized.text());
      redactions.add(redacted);
      if (redacted.text().isBlank()) {
        continue;
      }
      if (text.length() > 0) {
        text.append('\n');
      }
      if (loaded.isPdf()) {
        pageStarts.add(new CleanedDocument.PageStart(i + 1, text.length()));
      }
      text.append(redacted.text());
    }
    CleanedDocument document =
        new CleanedDocument(
            loaded.documentId(),
            loaded.documentName(),
            text.toString(),
            loaded.isPdf(),
            pageStarts);
    return new Cleaned(document, RedactionSummary.sum(redactions), removed);
  }
}
