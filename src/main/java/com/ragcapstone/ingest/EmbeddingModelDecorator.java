package com.ragcapstone.ingest;

import com.ragcapstone.config.EmbeddingProperties;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;

/** Wraps every {@link EmbeddingModel} bean in a {@link ResilientEmbeddingModel}. */
public class EmbeddingModelDecorator implements BeanPostProcessor {

  private final ObjectProvider<EmbeddingProperties> properties;
  private final ObjectProvider<Sleeper> sleeper;

  public EmbeddingModelDecorator(
      ObjectProvider<EmbeddingProperties> properties, ObjectProvider<Sleeper> sleeper) {
    this.properties = properties;
    this.sleeper = sleeper;
  }

  @Override
  public Object postProcessAfterInitialization(Object bean, String beanName) {
    if (bean instanceof EmbeddingModel model && !(bean instanceof ResilientEmbeddingModel)) {
      return new ResilientEmbeddingModel(
          model,
          properties.getObject().retry(),
          sleeper.getObject(),
          () -> ThreadLocalRandom.current().nextDouble());
    }
    return bean;
  }
}
