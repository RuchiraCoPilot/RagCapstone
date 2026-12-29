package com.ragcapstone.retrieval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragcapstone.config.EmbeddingModelProperties;
import com.ragcapstone.error.ExternalServiceError;
import com.ragcapstone.ingest.EmbeddingFailedException;
import com.ragcapstone.support.FakeEmbeddingModel;
import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;

class QueryEmbeddingServiceTest {

  private final FakeEmbeddingModel fake = new FakeEmbeddingModel();
  private final EmbeddingModelProperties props =
      new EmbeddingModelProperties("gemini-embedding-001", 768);

  private QueryEmbeddingService serviceWith(EmbeddingModel model) {
    DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
    if (model != null) {
      beans.registerSingleton("embeddingModel", model);
    }
    return new QueryEmbeddingService(beans.getBeanProvider(EmbeddingModel.class), props);
  }

  private static float[] vector(int size, float value) {
    float[] v = new float[size];
    java.util.Arrays.fill(v, value);
    return v;
  }

  @Test
  void embedsThroughTheEmbeddingModelBean() {
    float[] v768 = vector(768, 0.25f);
    fake.mapText("q", v768);
    QueryEmbeddingService service = serviceWith(fake);
    assertThat(service.embed("q")).isEqualTo(v768);
    assertThat(fake.receivedTexts()).containsExactly("q");
    assertThat(service.modelName()).isEqualTo("gemini-embedding-001");
    assertThat(service.dimensions()).isEqualTo(768);
  }

  @Test
  void wrongSizeAndNonFiniteVectorsAreInternalFailures() {
    float[] withNaN = vector(768, 0.5f);
    withNaN[10] = Float.NaN;
    fake.mapText("short", vector(767, 0.5f)).mapText("nan", withNaN);
    QueryEmbeddingService service = serviceWith(fake);
    for (String text : new String[] {"short", "nan"}) {
      assertThatThrownBy(() -> service.embed(text))
          .as(text)
          .isInstanceOf(IllegalStateException.class)
          .hasMessage("The embedding has the wrong shape.");
    }
  }

  @Test
  void embeddingFailureBecomesExternalServiceError() {
    fake.failAlways(() -> new EmbeddingFailedException("java.io.IOException", 4));
    assertThatThrownBy(() -> serviceWith(fake).embed("q"))
        .isInstanceOfSatisfying(
            ExternalServiceError.class,
            e -> {
              assertThat(e.code()).isEqualTo("EMBEDDING_SERVICE_ERROR");
              assertThat(e.getMessage()).isEqualTo("Embedding service failed.");
            });
  }

  @Test
  void missingModelIsNotConfigured() {
    QueryEmbeddingService service = serviceWith(null);
    assertThatThrownBy(() -> service.embed("q")).isInstanceOf(EmbeddingNotConfiguredError.class);
    assertThat(service.modelName()).isEqualTo("gemini-embedding-001");
    assertThat(service.dimensions()).isEqualTo(768);
  }
}
