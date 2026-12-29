package com.ragcapstone.retrieval;

import static org.assertj.core.api.Assertions.assertThat;

import com.ragcapstone.ingest.ResilientEmbeddingModel;
import com.ragcapstone.ingestion.chunking.TokenCounter;
import com.ragcapstone.ingestion.redaction.SensitiveDataRedactor;
import com.ragcapstone.ingestion.screening.InjectionScanner;
import com.ragcapstone.support.McpModeIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

class McpEmbeddingWiringTest extends McpModeIntegrationTest {

  @Autowired ApplicationContext context;

  @Test
  void embeddingModelIsPresentAndWrappedWhenTheKeyIsSet() {
    assertThat(context.getBeansOfType(EmbeddingModel.class).values())
        .hasSize(1)
        .allSatisfy(m -> assertThat(m).isInstanceOf(ResilientEmbeddingModel.class));
    assertThat(context.getBeansOfType(ChatModel.class)).isEmpty();
    assertThat(context.getBean(InjectionScanner.class)).isNotNull();
    assertThat(context.getBean(SensitiveDataRedactor.class)).isNotNull();
    assertThat(context.getBean(TokenCounter.class)).isNotNull();
  }
}
