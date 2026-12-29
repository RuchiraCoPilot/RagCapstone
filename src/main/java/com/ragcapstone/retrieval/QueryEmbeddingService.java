package com.ragcapstone.retrieval;

import com.ragcapstone.config.EmbeddingModelProperties;
import com.ragcapstone.error.ExternalServiceError;
import com.ragcapstone.ingest.EmbeddingFailedException;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * Embeds a question with the same {@link EmbeddingModel} bean the ingestion uses, so documents and
 * questions share one vector space. The model may be absent (MCP server without a Gemini key).
 */
@Component
public class QueryEmbeddingService {

  private final ObjectProvider<EmbeddingModel> models;
  private final EmbeddingModelProperties props;

  public QueryEmbeddingService(
      ObjectProvider<EmbeddingModel> models, EmbeddingModelProperties props) {
    this.models = models;
    this.props = props;
  }

  /** The vector for {@code text}; never reaches the caller with a wrong size or a NaN. */
  public float[] embed(String text) {
    EmbeddingModel model = models.getIfAvailable();
    if (model == null) {
      throw new EmbeddingNotConfiguredError();
    }
    float[] vector = callModel(model, text);
    requireShape(vector);
    return vector;
  }

  public String modelName() {
    return props.model();
  }

  public int dimensions() {
    return props.dimensions();
  }

  private static float[] callModel(EmbeddingModel model, String text) {
    try {
      return model.embed(text);
    } catch (EmbeddingFailedException e) {
      throw new ExternalServiceError("Embedding service failed.");
    }
  }

  private void requireShape(float[] vector) {
    if (vector == null || vector.length != props.dimensions()) {
      throw new IllegalStateException("The embedding has the wrong shape.");
    }
    for (float value : vector) {
      if (!Float.isFinite(value)) {
        throw new IllegalStateException("The embedding has the wrong shape.");
      }
    }
  }
}
