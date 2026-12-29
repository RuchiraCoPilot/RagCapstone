package com.ragcapstone.ingest;

import com.ragcapstone.config.EmbeddingProperties;
import java.time.Duration;
import java.util.function.DoubleSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;

/**
 * Retries transient embedding failures with growing, jittered delays. A final failure, transient or
 * not, becomes an {@link EmbeddingFailedException} that carries no text from the cause.
 */
public class ResilientEmbeddingModel implements EmbeddingModel {

  private static final Logger LOG = LoggerFactory.getLogger(ResilientEmbeddingModel.class);

  /** Up to this fraction is added to every delay so retries do not line up. */
  private static final double JITTER_FRACTION = 0.2;

  private final EmbeddingModel delegate;
  private final EmbeddingProperties.Retry retry;
  private final Sleeper sleeper;
  private final DoubleSupplier jitter;

  public ResilientEmbeddingModel(
      EmbeddingModel delegate,
      EmbeddingProperties.Retry retry,
      Sleeper sleeper,
      DoubleSupplier jitter) {
    this.delegate = delegate;
    this.retry = retry;
    this.sleeper = sleeper;
    this.jitter = jitter;
  }

  public EmbeddingModel delegate() {
    return delegate;
  }

  @Override
  public EmbeddingResponse call(EmbeddingRequest request) {
    int attempt = 0;
    while (true) {
      attempt++;
      try {
        return delegate.call(request);
      } catch (RuntimeException failure) {
        if (attempt > retry.maxRetries() || !TransientFailures.isTransient(failure)) {
          throw new EmbeddingFailedException(failure.getClass().getName(), attempt);
        }
        pause(attempt, failure);
      }
    }
  }

  private void pause(int attempt, RuntimeException failure) {
    Duration delay = delayAfter(attempt);
    LOG.warn(
        "Embedding call failed, retrying attempt={} exception={} delayMs={}",
        attempt,
        failure.getClass().getSimpleName(),
        delay.toMillis());
    try {
      sleeper.sleep(delay);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new EmbeddingFailedException(e.getClass().getName(), attempt);
    }
  }

  private Duration delayAfter(int failedAttempt) {
    double millis =
        retry.initialBackoff().toMillis() * Math.pow(retry.multiplier(), failedAttempt - 1);
    double capped = Math.min(millis, retry.maxBackoff().toMillis());
    return Duration.ofMillis(Math.round(capped * (1 + JITTER_FRACTION * jitter.getAsDouble())));
  }

  @Override
  public float[] embed(Document document) {
    return delegate.embed(document);
  }

  @Override
  public int dimensions() {
    return delegate.dimensions();
  }
}
