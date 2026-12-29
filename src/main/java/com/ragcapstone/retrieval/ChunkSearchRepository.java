package com.ragcapstone.retrieval;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.ConnectException;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The one similarity search: a fixed, parameterized query on the chunks joined to their documents,
 * with the access filter in the WHERE clause (RAG-14). Never puts text or parameter values in a
 * message or log.
 */
@Repository
public class ChunkSearchRepository {

  private static final String SEARCH_SQL =
      """
      SELECT c.id, c.content, c.metadata::text AS metadata, d.id AS document_id,
             d.name AS document_name,
             1 - (c.embedding <=> CAST(:vector AS vector)) AS score
      FROM document_chunks c
      JOIN documents d ON d.id = c.document_id
      WHERE c.metadata::jsonb ->> 'tenantId' = :tenantId
        AND c.metadata::jsonb ->> 'sensitivityLabel' IN (:sensitivityLabels)
        AND jsonb_exists_any(c.metadata::jsonb -> 'allowedRoles', ARRAY[:roles])
        AND jsonb_typeof(c.metadata::jsonb -> 'chunkIndex') = 'number'
        AND 1 - (c.embedding <=> CAST(:vector AS vector)) >= :threshold
      ORDER BY c.embedding <=> CAST(:vector AS vector), d.name,
               (c.metadata::jsonb ->> 'chunkIndex')::int
      LIMIT :topK
      """;

  private static final Logger LOG = LoggerFactory.getLogger(ChunkSearchRepository.class);
  private static final String CONNECTION_SQL_STATE_CLASS = "08";

  private final JdbcClient jdbc;
  private final TransactionTemplate readOnly;
  private final ObjectMapper mapper;

  public ChunkSearchRepository(
      JdbcClient jdbc, PlatformTransactionManager tm, ObjectMapper mapper) {
    this.jdbc = jdbc;
    this.readOnly = new TransactionTemplate(tm);
    this.readOnly.setReadOnly(true);
    this.mapper = mapper;
  }

  public List<ChunkHit> search(float[] vector, AccessFilter access, int topK, double threshold) {
    try {
      return readOnly.execute(status -> run(vector, access, topK, threshold));
    } catch (DataAccessException | TransactionException e) {
      if (isConnectionFailure(e)) {
        throw new DatabaseUnavailableError();
      }
      throw new IllegalStateException("The chunk search failed.", e);
    }
  }

  private List<ChunkHit> run(float[] vector, AccessFilter access, int topK, double threshold) {
    jdbc.sql("SET LOCAL hnsw.iterative_scan = strict_order").update();
    List<Row> rows =
        jdbc.sql(SEARCH_SQL)
            .param("vector", vectorText(vector))
            .param("tenantId", access.tenantId())
            .param("sensitivityLabels", access.sensitivityLabels())
            .param("roles", access.roles())
            .param("threshold", threshold)
            .param("topK", topK)
            .query((rs, n) ->
                new Row(
                    UUID.fromString(rs.getString("id")),
                    rs.getString("content"),
                    rs.getString("metadata"),
                    UUID.fromString(rs.getString("document_id")),
                    rs.getString("document_name"),
                    rs.getDouble("score")))
            .list();
    List<ChunkHit> hits = new ArrayList<>();
    for (Row row : rows) {
      toHit(row, mapper).ifPresent(hits::add);
    }
    return hits;
  }

  private record Row(
      UUID id,
      String content,
      String metadata,
      UUID documentId,
      String documentName,
      double score) {}

  private static java.util.Optional<ChunkHit> toHit(Row row, ObjectMapper mapper) {
    try {
      JsonNode meta = mapper.readTree(row.metadata());
      return java.util.Optional.of(
          new ChunkHit(
              row.id(),
              row.documentId(),
              row.documentName(),
              row.content(),
              row.score(),
              meta.path("chunkIndex").asInt(),
              integerOrNull(meta, "pageNumber"),
              integerOrNull(meta, "lastPageNumber"),
              meta.path("startOffset").asInt(),
              meta.path("endOffset").asInt(),
              meta.path("tenantId").asText(null),
              meta.path("sensitivityLabel").asText(null),
              rolesOf(meta.path("allowedRoles"))));
    } catch (java.io.IOException e) {
      LOG.warn(
          "Unreadable chunk metadata chunkId={} exception={}", row.id(), e.getClass().getName());
      return java.util.Optional.empty();
    }
  }

  private static Integer integerOrNull(JsonNode meta, String field) {
    JsonNode node = meta.path(field);
    return node.isIntegralNumber() ? node.asInt() : null;
  }

  private static List<String> rolesOf(JsonNode node) {
    if (!node.isArray()) {
      return List.of();
    }
    List<String> roles = new ArrayList<>();
    for (JsonNode role : node) {
      if (!role.isTextual()) {
        return List.of();
      }
      roles.add(role.asText());
    }
    return roles;
  }

  private static String vectorText(float[] vector) {
    StringBuilder sb = new StringBuilder("[");
    for (int i = 0; i < vector.length; i++) {
      if (i > 0) {
        sb.append(',');
      }
      sb.append(String.format(Locale.ROOT, "%s", vector[i]));
    }
    return sb.append(']').toString();
  }

  private static boolean isConnectionFailure(Throwable failure) {
    for (Throwable t = failure; t != null; t = t.getCause()) {
      if (t instanceof CannotGetJdbcConnectionException
          || t instanceof CannotCreateTransactionException
          || t instanceof ConnectException) {
        return true;
      }
      if (t instanceof SQLException sql
          && sql.getSQLState() != null
          && sql.getSQLState().startsWith(CONNECTION_SQL_STATE_CLASS)) {
        return true;
      }
    }
    return false;
  }
}
