package com.ragcapstone.support;

import com.ragcapstone.support.RetrievalTestData.ChunkSpec;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * A fixed set of 12 chunks over 3 documents and 6 (question, expected chunk) pairs (RAG-25). Every
 * expected chunk is allowed for the local tenant; for each there is a decoy with the identical
 * vector that the access filter must keep out (another tenant, label or role).
 */
public final class RetrievalEvaluationSet {

  /** A question and the chunk that must come first for it. */
  public record Case(String question, UUID expectedChunkId) {}

  private final List<Case> cases = new ArrayList<>();
  private final Set<UUID> decoyChunkIds = new HashSet<>();

  public RetrievalEvaluationSet(RetrievalTestData data, FakeEmbeddingModel fake) {
    UUID[] documents = {
      data.document("eval-handbook.pdf"),
      data.document("eval-policy.pdf"),
      data.document("eval-faq.pdf")
    };
    for (int i = 0; i < 6; i++) {
      float[] axis = new float[FakeEmbeddingModel.DIMENSIONS];
      axis[10 + i] = 1.0f;
      String question = "evaluation question " + i;
      fake.mapText(question, axis);
      UUID doc = documents[i % 3];
      UUID expected =
          data.chunkWithVector(doc, ChunkSpec.of(i * 2, "fake allowed text " + i, 0), axis);
      cases.add(new Case(question, expected));
      decoyChunkIds.add(data.chunkWithVector(doc, decoySpec(i), axis));
    }
  }

  private static ChunkSpec decoySpec(int i) {
    String tenant = i % 3 == 0 ? "other" : "local";
    String label = i % 3 == 1 ? "restricted" : "internal";
    List<String> roles = i % 3 == 2 ? List.of("admin") : List.of("reader");
    return new ChunkSpec(i * 2 + 1, "fake decoy text " + i, 0, tenant, label, roles, null, null);
  }

  public List<Case> cases() {
    return cases;
  }

  public Set<UUID> decoyChunkIds() {
    return decoyChunkIds;
  }
}
