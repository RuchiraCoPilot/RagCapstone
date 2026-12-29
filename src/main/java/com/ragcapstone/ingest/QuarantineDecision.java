package com.ragcapstone.ingest;

import com.ragcapstone.ingestion.DocumentChunk;
import java.util.List;

/** What to do with a screened document: hold all of it, or store it and hold some chunks. */
public sealed interface QuarantineDecision {

  /** Nothing is stored; every chunk is held for review. {@code flags} name why. */
  record Hold(List<String> flags) implements QuarantineDecision {}

  /** The clean chunks are stored; the flagged ones (possibly none) are held. */
  record Store(List<DocumentChunk> clean, List<DocumentChunk> flagged)
      implements QuarantineDecision {}
}
