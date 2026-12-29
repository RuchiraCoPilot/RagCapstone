package com.ragcapstone.ingest;

import com.ragcapstone.error.ErrorResponse.FieldIssue;
import com.ragcapstone.error.ValidationError;
import java.text.Normalizer;
import java.util.List;

/** Turns the name a client sent into the document's identity: no path, NFC, sane length. */
final class UploadedFileName {

  static final int MAX_LENGTH = 255;

  private UploadedFileName() {}

  static String normalize(String original) {
    String name = original == null ? "" : original;
    int cut = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
    name = Normalizer.normalize(name.substring(cut + 1), Normalizer.Form.NFC);
    if (name.isBlank()) {
      throw invalid("The file needs a name.");
    }
    if (name.length() > MAX_LENGTH) {
      throw invalid("The file name is longer than " + MAX_LENGTH + " characters.");
    }
    if (name.codePoints().anyMatch(Character::isISOControl)) {
      throw invalid("The file name contains control characters.");
    }
    return name;
  }

  private static ValidationError invalid(String issue) {
    return new ValidationError(
        "The file name is not valid.", List.of(new FieldIssue("file", issue)));
  }
}
