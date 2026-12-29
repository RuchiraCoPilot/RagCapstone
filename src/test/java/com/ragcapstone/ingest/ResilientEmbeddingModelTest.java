package com.ragcapstone.ingest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragcapstone.config.EmbeddingProperties;
import com.ragcapstone.support.FakeEmbeddingModel;
import com.ragcapstone.support.RecordingSleeper;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.ai.embedding.EmbeddingOptions;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.retry.NonTransientAiException;
import org.springframework.ai.retry.TransientAiException;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class ResilientEmbeddingModelTest {

  private static final EmbeddingProperties.Retry RETRY =
      new EmbeddingProperties.Retry(3, Duration.ofSeconds(1), 2.0, Duration.ofSeconds(4));

  private final FakeEmbeddingModel fake = new FakeEmbeddingModel();
  private final RecordingSleeper sleeper = new RecordingSleeper();

  private ResilientEmbeddingModel model(double jitter) {
    return new ResilientEmbeddingModel(fake, RETRY, sleeper, () -> jitter);
  }

  private static EmbeddingRequest request() {
    return new EmbeddingRequest(List.of("some text"), EmbeddingOptions.builder().build());
  }

  @Test
  void retriesTransientFailuresThreeTimesWithBackoff() {
    ResilientEmbeddingModel model =
        new ResilientEmbeddingModel(new FlakyModel(3), RETRY, sleeper, () -> 0.0);
    assertThat(model.call(request()).getResults()).hasSize(1);
    assertThat(sleeper.delays())
        .containsExactly(Duration.ofSeconds(1), Duration.ofSeconds(2), Duration.ofSeconds(4));
  }

  @Test
  void jitterStaysWithinTwentyPercent() {
    ResilientEmbeddingModel model =
        new ResilientEmbeddingModel(new FlakyModel(3), RETRY, sleeper, () -> 0.5);
    model.call(request());
    assertThat(sleeper.delays())
        .containsExactly(Duration.ofMillis(1100), Duration.ofMillis(2200), Duration.ofMillis(4400));
  }

  @Test
  void givesUpAfterTheLastRetry() {
    FlakyModel flaky = new FlakyModel(4);
    ResilientEmbeddingModel model = new ResilientEmbeddingModel(flaky, RETRY, sleeper, () -> 0.0);
    assertThatThrownBy(() -> model.call(request()))
        .isInstanceOfSatisfying(
            EmbeddingFailedException.class,
            e -> {
              assertThat(e.attempts()).isEqualTo(4);
              assertThat(e.causeClass()).isEqualTo(TransientAiException.class.getName());
              assertThat(e.getMessage()).isEqualTo("Embedding service failed.");
              assertThat(e.getCause()).isNull();
              assertThat(e.getMessage()).doesNotContain("doc-text");
            });
    assertThat(flaky.attempts).isEqualTo(4);
  }

  @Test
  void nonTransientFailureIsNotRetried() {
    fake.failAlways(() -> new IllegalStateException("bad"));
    assertThatThrownBy(() -> model(0.0).call(request()))
        .isInstanceOf(EmbeddingFailedException.class);
    assertThat(fake.calls()).isEqualTo(1);
    assertThat(sleeper.delays()).isEmpty();
  }

  @Test
  void classifiesFailures() {
    assertThat(TransientFailures.isTransient(new TransientAiException("x"))).isTrue();
    assertThat(TransientFailures.isTransient(new RuntimeException(new IOException("x")))).isTrue();
    assertThat(TransientFailures.isTransient(new IllegalArgumentException("x"))).isFalse();
    assertThat(TransientFailures.isTransient(new NonTransientAiException("x"))).isFalse();
    assertThat(
            TransientFailures.isTransient(
                new RuntimeException(new com.google.genai.errors.ApiException(429, "RATE", "x"))))
        .isTrue();
    assertThat(
            TransientFailures.isTransient(
                new com.google.genai.errors.ApiException(503, "UNAVAILABLE", "x")))
        .isTrue();
    assertThat(
            TransientFailures.isTransient(
                new com.google.genai.errors.ApiException(400, "INVALID", "x")))
        .isFalse();
  }

  @Test
  void retriesAreLoggedAtWarnWithoutMessages(CapturedOutput out) {
    ResilientEmbeddingModel model =
        new ResilientEmbeddingModel(new FlakyModel(1), RETRY, sleeper, () -> 0.0);
    model.call(request());
    String all = out.getAll();
    assertThat(all).contains("WARN").contains("TransientAiException").contains("delayMs=1000");
    assertThat(all).doesNotContain("doc-text-xyz");
  }

  /** Fails with a transient error {@code failures} times, then succeeds. */
  private static final class FlakyModel extends FakeEmbeddingModel {
    private final int failures;
    int attempts;

    FlakyModel(int failures) {
      this.failures = failures;
    }

    @Override
    public org.springframework.ai.embedding.EmbeddingResponse call(EmbeddingRequest request) {
      attempts++;
      if (attempts <= failures) {
        throw new TransientAiException("doc-text-xyz");
      }
      return super.call(request);
    }
  }
}
