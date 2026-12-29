package com.ragcapstone.retrieval;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragcapstone.support.RetrievalIntegrationTest;
import com.ragcapstone.support.RetrievalTestData;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(
    properties = {"rag.retrieval.top-k=2", "rag.retrieval.similarity-threshold=0.9"})
class RetrievalConfiguredDefaultsTest extends RetrievalIntegrationTest {

  @Autowired RetrievalService service;

  @Test
  void configuredDefaultsChangeBothValues() {
    data.scoredChunks("eight.pdf", 0.95, 0.92, 0.91, 0.88, 0.85, 0.80, 0.7499, 0.50);
    AccessFilter access = new AccessFilter("local", List.of("internal"), List.of("reader"));
    RetrievalResult byDefault =
        service.retrieve(new RetrievalRequest(RetrievalTestData.QUERY_TEXT, access, null, null));
    assertThat(byDefault.chunks()).hasSize(2);
    assertThat(byDefault.topK()).isEqualTo(2);
    assertThat(byDefault.similarityThreshold()).isEqualTo(0.9);
    RetrievalResult wide =
        service.retrieve(new RetrievalRequest(RetrievalTestData.QUERY_TEXT, access, 50, null));
    assertThat(wide.chunks()).hasSize(3);
  }
}
