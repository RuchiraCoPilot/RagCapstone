package com.ragcapstone.retrieval;

import com.ragcapstone.config.RetrievalProperties;
import com.ragcapstone.error.ValidationError;
import com.ragcapstone.ingestion.chunking.TokenCounter;
import com.ragcapstone.ingestion.redaction.RedactionResult;
import com.ragcapstone.ingestion.redaction.SensitiveDataRedactor;
import com.ragcapstone.ingestion.screening.InjectionScanner;
import com.ragcapstone.ingestion.screening.SignatureMatch;
import com.ragcapstone.ingestion.text.TextNormalizer;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Checks a question before it goes anywhere: not blank, within the token limit (RAG-22), no
 * injection phrase (RAG-20); then masks personal data and secrets (DATA-10). The cheap checks run
 * first. Never logs the question.
 */
@Component
public class QueryGuard {

  private static final Logger SECURITY = LoggerFactory.getLogger("ragcapstone.security");

  private final TextNormalizer normalizer;
  private final TokenCounter tokens;
  private final InjectionScanner scanner;
  private final SensitiveDataRedactor redactor;
  private final RetrievalProperties props;

  public QueryGuard(
      TextNormalizer normalizer,
      TokenCounter tokens,
      InjectionScanner scanner,
      SensitiveDataRedactor redactor,
      RetrievalProperties props) {
    this.normalizer = normalizer;
    this.tokens = tokens;
    this.scanner = scanner;
    this.redactor = redactor;
    this.props = props;
  }

  public GuardedQuery check(String query) {
    if (query == null || normalizer.normalize(query).text().isBlank()) {
      throw new ValidationError("The question is empty.");
    }
    int tokenCount = tokens.count(query);
    if (tokenCount > props.maxQueryTokens()) {
      throw new QueryTooLongError(props.maxQueryTokens());
    }
    rejectInjection(query);
    return new GuardedQuery(redact(query), tokenCount);
  }

  private void rejectInjection(String query) {
    List<SignatureMatch> matches = scanner.scan(query);
    if (matches.isEmpty()) {
      return;
    }
    List<String> categories = matches.stream().map(SignatureMatch::category).toList();
    QueryRejectedError error = new QueryRejectedError(categories);
    SECURITY.warn(
        "event=query_rejected categories={} signatureVersion={} queryHash={}",
        error.categories(),
        scanner.signatureVersion(),
        Hashing.sha256Hex(query));
    throw error;
  }

  private String redact(String query) {
    RedactionResult result = redactor.redact(query);
    if (!result.countsByType().isEmpty()) {
      SECURITY.info("event=query_redacted counts={}", result.countsByType());
    }
    return result.text();
  }
}
