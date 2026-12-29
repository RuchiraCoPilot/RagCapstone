package com.ragcapstone.retrieval;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragcapstone.web.RequestIdFilter;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Writes one JSON line per retrieval call to the {@code ragcapstone.retrieval-audit} logger
 * (DATA-03, RAG-24): hashes, IDs, scores and outcome. Never the question, chunk text or document
 * names. A failure to write is reported by class name only and never reaches the caller.
 */
@Component
public class RetrievalAuditLogger {

  private static final Logger AUDIT = LoggerFactory.getLogger("ragcapstone.retrieval-audit");
  private static final Logger LOG = LoggerFactory.getLogger(RetrievalAuditLogger.class);

  private final ObjectMapper mapper;
  private final Clock clock;
  private final Consumer<String> sink;
  private final Consumer<String> errorSink;

  @Autowired
  public RetrievalAuditLogger(ObjectMapper mapper) {
    this(mapper, Clock.systemUTC(), AUDIT::info, LOG::error);
  }

  RetrievalAuditLogger(
      ObjectMapper mapper, Clock clock, Consumer<String> sink, Consumer<String> errorSink) {
    this.mapper = mapper;
    this.clock = clock;
    this.sink = sink;
    this.errorSink = errorSink;
  }

  public void record(AuditEntry entry) {
    try {
      sink.accept(mapper.writeValueAsString(toLine(entry)));
    } catch (Exception e) {
      errorSink.accept("Retrieval audit write failed exception=" + e.getClass().getName());
    }
  }

  private Map<String, Object> toLine(AuditEntry entry) {
    RetrievalRequest request = entry.request();
    AccessFilter access = request == null ? null : request.access();
    Map<String, Object> line = new LinkedHashMap<>();
    line.put("timestamp", clock.instant().toString());
    line.put("requestId", requestId());
    line.put("caller", entry.caller());
    line.put(
        "queryHash",
        request == null || request.query() == null ? null : Hashing.sha256Hex(request.query()));
    line.put(
        "tenantHash",
        access == null || access.tenantId() == null ? null : Hashing.sha256Hex(access.tenantId()));
    line.put("filters", filters(access));
    line.put("topK", entry.topK());
    line.put("similarityThreshold", entry.similarityThreshold());
    line.put("embeddingModel", entry.embeddingModel());
    line.put("outcome", entry.outcome().name());
    line.put("results", results(entry.chunks()));
    line.put("latencyMs", entry.latencyMs());
    return line;
  }

  private static Map<String, Object> filters(AccessFilter access) {
    if (access == null) {
      return null;
    }
    Map<String, Object> filters = new LinkedHashMap<>();
    filters.put("sensitivityLabels", access.sensitivityLabels());
    filters.put("roles", access.roles());
    return filters;
  }

  private static List<Map<String, Object>> results(List<RetrievedChunk> chunks) {
    List<Map<String, Object>> out = new ArrayList<>();
    for (RetrievedChunk chunk : chunks == null ? List.<RetrievedChunk>of() : chunks) {
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("chunkId", chunk.chunkId());
      item.put("documentId", chunk.documentId());
      item.put("chunkIndex", chunk.chunkIndex());
      item.put("score", chunk.score());
      item.put("withheld", chunk.withheld());
      out.add(item);
    }
    return out;
  }

  private static String requestId() {
    String fromMdc = MDC.get(RequestIdFilter.MDC_KEY);
    return fromMdc != null && !fromMdc.isBlank() ? fromMdc : UUID.randomUUID().toString();
  }
}
