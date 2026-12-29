package com.ragcapstone.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragcapstone.ingestion.DocumentProcessingService;
import com.ragcapstone.ingestion.DocumentResult;
import com.ragcapstone.ingestion.DocumentSource;
import com.ragcapstone.ingestion.DocumentStatus;
import com.ragcapstone.support.IngestionTestContext;
import java.util.List;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

class SmokeTestPdfTest {

  @Test
  void samplePdfIsTenPagesCleanAndChunkable() throws Exception {
    ClassPathResource pdf = new ClassPathResource("mcp/ragcapstone-smoke-test.pdf");
    try (PDDocument doc = Loader.loadPDF(pdf.getContentAsByteArray())) {
      assertThat(doc.getNumberOfPages()).isEqualTo(10);
    }
    IngestionTestContext.runner()
        .run(ctx -> {
          assertThat(ctx).hasNotFailed();
          DocumentResult result =
              ctx.getBean(DocumentProcessingService.class)
                  .process(List.of(new DocumentSource("ragcapstone-smoke-test.pdf", pdf)))
                  .documents()
                  .get(0);
          assertThat(result.status()).isEqualTo(DocumentStatus.CHUNKED);
          assertThat(result.screening().flagged()).isFalse();
          assertThat(result.chunks()).hasSizeGreaterThan(1).noneMatch(c -> c.flagged());
          assertThat(result.redactions().countsByType()).isEmpty();
        });
  }
}
