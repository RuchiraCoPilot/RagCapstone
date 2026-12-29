package com.ragcapstone.support;

import com.ragcapstone.ingest.DocumentWriter;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Inserts documents and chunks with exact cosine scores against {@link #queryVector()}. */
public final class RetrievalTestData {

  public static final String QUERY_TEXT = "retrieval test question";

  /** Describes one chunk row; defaults are tenant local, label internal, roles [reader]. */
  public record ChunkSpec(
      int chunkIndex,
      String text,
      double score,
      String tenantId,
      String sensitivityLabel,
      List<String> roles,
      Integer pageNumber,
      Integer lastPageNumber) {

    public static ChunkSpec of(int chunkIndex, String text, double score) {
      return new ChunkSpec(
          chunkIndex, text, score, "local", "internal", List.of("reader"), null, null);
    }
  }

  private final JdbcTemplate jdbc;
  private final DocumentWriter writer;

  public RetrievalTestData(DataSource appDataSource) {
    this.jdbc = new JdbcTemplate(appDataSource);
    this.writer = new DocumentWriter(JdbcClient.create(appDataSource));
  }

  public UUID document(String name) {
    return writer.upsertAndLock(name, "sha-" + name, "application/pdf", null).id();
  }

  public UUID chunk(UUID documentId, int chunkIndex, String text, double score) {
    return chunk(documentId, ChunkSpec.of(chunkIndex, text, score));
  }

  public UUID chunk(UUID documentId, ChunkSpec spec) {
    return chunkWithVector(documentId, spec, vectorAtScore(spec.score()));
  }

  /** A chunk stored with exactly this vector ({@code spec.score()} is ignored). */
  public UUID chunkWithVector(UUID documentId, ChunkSpec spec, float[] vector) {
    UUID id = UUID.randomUUID();
    insertRow(id, spec.text(), metadataOf(documentId, spec), vector);
    return id;
  }

  /** One document with a default-tagged chunk per score, chunk index = position. */
  public UUID scoredChunks(String documentName, double... scores) {
    UUID document = document(documentName);
    for (int i = 0; i < scores.length; i++) {
      chunk(document, i, "chunk text " + i, scores[i]);
    }
    return document;
  }

  /** A row whose metadata is whatever the caller gives, for malformed-row tests. */
  public void rawChunk(UUID documentId, String metadataJson, double score) {
    insertRow(UUID.randomUUID(), "raw chunk text", metadataJson, vectorAtScore(score));
  }

  private void insertRow(UUID id, String text, String metadata, float[] vector) {
    jdbc.update(
        "INSERT INTO document_chunks (id, content, metadata, embedding)"
            + " VALUES (?, ?, CAST(? AS json), CAST(? AS vector))",
        id,
        text,
        metadata,
        asText(vector));
  }

  private static String metadataOf(UUID documentId, ChunkSpec s) {
    StringBuilder sb = new StringBuilder("{");
    sb.append("\"documentId\":\"").append(documentId).append("\",");
    sb.append("\"chunkIndex\":").append(s.chunkIndex()).append(",");
    sb.append("\"startOffset\":").append(s.chunkIndex() * 100).append(",");
    sb.append("\"endOffset\":").append(s.chunkIndex() * 100 + 99).append(",");
    sb.append("\"tokenCount\":10,");
    sb.append("\"tenantId\":\"").append(s.tenantId()).append("\",");
    sb.append("\"sensitivityLabel\":\"").append(s.sensitivityLabel()).append("\",");
    sb.append("\"allowedRoles\":[");
    sb.append(String.join(",", s.roles().stream().map(r -> "\"" + r + "\"").toList())).append("]");
    if (s.pageNumber() != null) {
      sb.append(",\"pageNumber\":").append(s.pageNumber());
    }
    if (s.lastPageNumber() != null) {
      sb.append(",\"lastPageNumber\":").append(s.lastPageNumber());
    }
    return sb.append("}").toString();
  }

  /** 1.0 on axis 0, zeros elsewhere. */
  public static float[] queryVector() {
    float[] v = new float[FakeEmbeddingModel.DIMENSIONS];
    v[0] = 1.0f;
    return v;
  }

  /** A vector whose cosine similarity to {@link #queryVector()} is exactly {@code s}. */
  public static float[] vectorAtScore(double s) {
    float[] v = new float[FakeEmbeddingModel.DIMENSIONS];
    v[0] = (float) s;
    v[1] = (float) Math.sqrt(1 - s * s);
    return v;
  }

  static String asText(float[] vector) {
    StringBuilder sb = new StringBuilder("[");
    for (int i = 0; i < vector.length; i++) {
      if (i > 0) {
        sb.append(',');
      }
      sb.append(String.format(Locale.ROOT, "%s", vector[i]));
    }
    return sb.append(']').toString();
  }
}
