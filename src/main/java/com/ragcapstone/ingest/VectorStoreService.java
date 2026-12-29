package com.ragcapstone.ingest;

import com.ragcapstone.config.IngestProperties;
import com.ragcapstone.ingestion.DocumentChunk;
import com.ragcapstone.ingestion.DocumentResult;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Replaces a document's stored chunks in one transaction: lock the document row, delete the old
 * chunks, embed and add the new ones, save the held chunks, update the counts. Any failure rolls
 * everything back, so the previous version stays searchable.
 */
@Service
@Profile("!mcp")
public class VectorStoreService {

  private static final Logger LOG = LoggerFactory.getLogger(VectorStoreService.class);

  private final VectorStore vectorStore;
  private final DocumentWriter writer;
  private final QuarantinedChunkRepository quarantine;
  private final TransactionTemplate transaction;

  public VectorStoreService(
      VectorStore vectorStore,
      DocumentWriter writer,
      QuarantinedChunkRepository quarantine,
      PlatformTransactionManager transactionManager,
      IngestProperties props) {
    this.vectorStore = vectorStore;
    this.writer = writer;
    this.quarantine = quarantine;
    this.transaction = new TransactionTemplate(transactionManager);
    this.transaction.setTimeout((int) props.transactionTimeout().toSeconds());
  }

  public StoredDocument replace(
      DocumentResult result,
      List<DocumentChunk> clean,
      List<DocumentChunk> flagged,
      UUID auditIdOrNull) {
    return transaction.execute(
        status -> replaceInTransaction(result, clean, flagged, auditIdOrNull));
  }

  private StoredDocument replaceInTransaction(
      DocumentResult result,
      List<DocumentChunk> clean,
      List<DocumentChunk> flagged,
      UUID auditIdOrNull) {
    DocumentWriter.UpsertResult document =
        writer.upsertAndLock(
            result.documentName(), result.sha256(), result.mediaType(), result.pageCount());
    writer.deleteChunks(document.id());
    if (!clean.isEmpty()) {
      vectorStore.add(clean.stream().map(chunk -> toDocument(document.id(), chunk)).toList());
    }
    int held = holdFlagged(document.id(), result, flagged, auditIdOrNull);
    writer.updateCounts(document.id(), clean.size(), held);
    return new StoredDocument(document.id(), !document.inserted(), clean.size(), held);
  }

  private int holdFlagged(
      UUID documentId, DocumentResult result, List<DocumentChunk> flagged, UUID auditIdOrNull) {
    if (flagged.isEmpty()) {
      return 0;
    }
    if (auditIdOrNull == null) {
      LOG.warn(
          "Flagged chunks dropped because no audit record exists documentId={} count={}",
          documentId,
          flagged.size());
      return 0;
    }
    List<com.ragcapstone.ingestion.DocumentFlag> documentFlags = result.screening().flags();
    quarantine.saveAll(
        flagged.stream()
            .map(chunk ->
                QuarantinedChunkEntity.from(auditIdOrNull, documentId, documentFlags, chunk))
            .toList());
    return flagged.size();
  }

  private static Document toDocument(UUID documentId, DocumentChunk chunk) {
    Map<String, Object> metadata = new HashMap<>();
    metadata.put("documentId", documentId.toString());
    metadata.put("chunkIndex", chunk.chunkIndex());
    metadata.put("startOffset", chunk.startOffset());
    metadata.put("endOffset", chunk.endOffset());
    metadata.put("tokenCount", chunk.tokenCount());
    metadata.put("tenantId", chunk.access().tenantId());
    metadata.put("sensitivityLabel", chunk.access().sensitivityLabel());
    metadata.put("allowedRoles", chunk.access().allowedRoles());
    if (chunk.pageNumber() != null) {
      metadata.put("pageNumber", chunk.pageNumber());
    }
    if (chunk.lastPageNumber() != null) {
      metadata.put("lastPageNumber", chunk.lastPageNumber());
    }
    return new Document(UUID.randomUUID().toString(), chunk.text(), metadata);
  }
}
