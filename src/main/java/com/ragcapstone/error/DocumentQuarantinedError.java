package com.ragcapstone.error;

import com.ragcapstone.error.ErrorResponse.FieldIssue;
import java.util.List;

/** The whole upload was held back for review; the details list the flag types. */
public class DocumentQuarantinedError extends UnprocessableDocumentError {

  public DocumentQuarantinedError(List<FieldIssue> details) {
    super(
        "DOCUMENT_QUARANTINED", "The document was held for review and is not searchable.", details);
  }
}
