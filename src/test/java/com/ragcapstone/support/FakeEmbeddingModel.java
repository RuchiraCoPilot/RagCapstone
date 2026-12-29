package com.ragcapstone.support;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;

/** A deterministic 768-dimension embedding model that can be told to fail. No network. */
public class FakeEmbeddingModel implements EmbeddingModel {

  public static final int DIMENSIONS = 768;

  private final List<Integer> batchSizes = new ArrayList<>();
  private int calls;
  private int failOnCall = -1;
  private boolean failAlways;
  private Supplier<RuntimeException> failure;
  private Runnable beforeCall = () -> {};

  @Override
  public synchronized EmbeddingResponse call(EmbeddingRequest request) {
    calls++;
    batchSizes.add(request.getInstructions().size());
    Runnable hook = beforeCall;
    if (failAlways || calls == failOnCall) {
      throw failure.get();
    }
    List<Embedding> embeddings = new ArrayList<>();
    List<String> texts = request.getInstructions();
    for (int i = 0; i < texts.size(); i++) {
      embeddings.add(new Embedding(vectorFor(texts.get(i)), i));
    }
    hook.run();
    return new EmbeddingResponse(embeddings);
  }

  @Override
  public float[] embed(Document document) {
    return vectorFor(document.getText());
  }

  @Override
  public int dimensions() {
    return DIMENSIONS;
  }

  public static float[] vectorFor(String text) {
    float[] vector = new float[DIMENSIONS];
    int seed = text == null ? 0 : text.hashCode();
    for (int i = 0; i < DIMENSIONS; i++) {
      vector[i] = ((seed * 31 + i * 17) % 1000) / 1000f + 0.001f;
    }
    return vector;
  }

  public synchronized int calls() {
    return calls;
  }

  public synchronized List<Integer> batchSizes() {
    return List.copyOf(batchSizes);
  }

  /** The nth call (1-based) throws what {@code failureSupplier} gives. */
  public synchronized void failOnCall(int n, Supplier<RuntimeException> failureSupplier) {
    this.failOnCall = n;
    this.failure = failureSupplier;
  }

  public synchronized void failAlways(Supplier<RuntimeException> failureSupplier) {
    this.failAlways = true;
    this.failure = failureSupplier;
  }

  /** Runs after a call has produced its vectors, before it returns (used to hold a call open). */
  public synchronized void afterEachCall(Runnable hook) {
    this.beforeCall = hook;
  }

  public synchronized void reset() {
    calls = 0;
    batchSizes.clear();
    failOnCall = -1;
    failAlways = false;
    failure = null;
    beforeCall = () -> {};
  }
}
