package com.ragcapstone.ingest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragcapstone.support.PgvectorTestDatabase;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

class IngestSchemaTest {

  private static PgvectorTestDatabase db;

  private static String zeros768() {
    return "[" + "0,".repeat(767) + "0]";
  }

  @BeforeAll
  static void migrate() {
    db = PgvectorTestDatabase.startNew();
    Flyway.configure()
        .dataSource(
            db.jdbcUrl("rag"), PgvectorTestDatabase.APP_USER, PgvectorTestDatabase.APP_PASSWORD)
        .load()
        .migrate();
  }

  @AfterAll
  static void stop() {
    db.stop();
  }

  private static Connection connect(String user, String password) throws SQLException {
    return DriverManager.getConnection(db.jdbcUrl("rag"), user, password);
  }

  private static Connection app() throws SQLException {
    return connect(PgvectorTestDatabase.APP_USER, PgvectorTestDatabase.APP_PASSWORD);
  }

  private static UUID insertDocument(Connection c, String name) throws SQLException {
    try (PreparedStatement ps =
        c.prepareStatement(
            "INSERT INTO documents (name, sha256, media_type, chunk_count,"
                + " quarantined_chunk_count, last_ingested_at) VALUES (?, 'abc', 'application/pdf',"
                + " 0, 0, now()) RETURNING id")) {
      ps.setString(1, name);
      try (ResultSet rs = ps.executeQuery()) {
        rs.next();
        return rs.getObject(1, UUID.class);
      }
    }
  }

  private static void insertChunk(Connection c, String metadata) throws SQLException {
    try (PreparedStatement ps =
        c.prepareStatement(
            "INSERT INTO document_chunks (id, content, metadata, embedding)"
                + " VALUES (?, 'text', ?::jsonb, ?::vector)")) {
      ps.setObject(1, UUID.randomUUID());
      ps.setString(2, metadata);
      ps.setString(3, zeros768());
      ps.executeUpdate();
    }
  }

  private static String sqlState(Throwable t) {
    return ((SQLException) t).getSQLState();
  }

  private static List<String> columns(Connection c, String table) throws SQLException {
    List<String> out = new ArrayList<>();
    try (PreparedStatement ps =
        c.prepareStatement(
            "SELECT column_name || ':' || data_type || ':' || is_nullable FROM"
                + " information_schema.columns WHERE table_name = ? ORDER BY column_name")) {
      ps.setString(1, table);
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          out.add(rs.getString(1));
        }
      }
    }
    return out;
  }

  @Test
  void columnsMatchTheDesign() throws Exception {
    try (Connection c = app()) {
      assertThat(columns(c, "documents"))
          .containsExactlyInAnyOrder(
              "id:uuid:NO",
              "name:text:NO",
              "sha256:text:NO",
              "media_type:text:NO",
              "page_count:integer:YES",
              "chunk_count:integer:NO",
              "quarantined_chunk_count:integer:NO",
              "last_ingested_at:timestamp with time zone:NO",
              "created_at:timestamp with time zone:NO",
              "updated_at:timestamp with time zone:NO");
      assertThat(columns(c, "document_chunks"))
          .containsExactlyInAnyOrder(
              "id:uuid:NO",
              "content:text:YES",
              "metadata:json:YES",
              "embedding:USER-DEFINED:YES",
              "document_id:uuid:NO",
              "created_at:timestamp with time zone:NO",
              "updated_at:timestamp with time zone:NO");
      assertThat(columns(c, "quarantined_chunks"))
          .containsExactlyInAnyOrder(
              "id:uuid:NO",
              "ingestion_audit_record_id:uuid:NO",
              "document_id:uuid:YES",
              "chunk_index:integer:NO",
              "content:text:NO",
              "start_offset:integer:NO",
              "end_offset:integer:NO",
              "page_number:integer:YES",
              "last_page_number:integer:YES",
              "token_count:integer:NO",
              "chunk_flags:ARRAY:NO",
              "document_flags:ARRAY:NO",
              "tenant_id:text:NO",
              "sensitivity_label:text:NO",
              "allowed_roles:ARRAY:NO",
              "created_at:timestamp with time zone:NO",
              "updated_at:timestamp with time zone:NO");
      assertThat(columns(c, "ingestion_audit_records"))
          .containsExactlyInAnyOrder(
              "id:uuid:NO",
              "request_id:text:NO",
              "connector_id:text:NO",
              "document_id:uuid:YES",
              "sha256:text:YES",
              "media_type:text:YES",
              "decision:text:NO",
              "reason:text:YES",
              "document_flags:ARRAY:NO",
              "chunk_flag_counts:jsonb:NO",
              "redaction_counts:jsonb:NO",
              "signature_version:text:YES",
              "stored_chunk_count:integer:NO",
              "quarantined_chunk_count:integer:NO",
              "latency_ms:bigint:NO",
              "created_at:timestamp with time zone:NO",
              "updated_at:timestamp with time zone:NO");
    }
  }

  @Test
  void chunkTableTakesPgVectorStoreRows() throws Exception {
    try (Connection c = app()) {
      UUID id = insertDocument(c, "chunks-" + UUID.randomUUID());
      insertChunk(c, "{\"documentId\":\"" + id + "\",\"chunkIndex\":0}");
      try (Statement st = c.createStatement();
          ResultSet rs =
              st.executeQuery(
                  "SELECT document_id, vector_dims(embedding) FROM document_chunks"
                      + " WHERE document_id = '"
                      + id
                      + "'")) {
        assertThat(rs.next()).isTrue();
        assertThat(rs.getObject(1, UUID.class)).isEqualTo(id);
        assertThat(rs.getInt(2)).isEqualTo(768);
      }
      assertThatThrownBy(() -> insertChunk(c, "{\"documentId\":\"" + UUID.randomUUID() + "\"}"))
          .satisfies(t -> assertThat(sqlState(t)).isEqualTo("23503"));
      assertThatThrownBy(() -> insertChunk(c, "{\"chunkIndex\":1}"))
          .satisfies(t -> assertThat(sqlState(t)).isEqualTo("23502"));
      try (Statement st = c.createStatement()) {
        st.executeUpdate("DELETE FROM documents WHERE id = '" + id + "'");
        try (ResultSet rs =
            st.executeQuery(
                "SELECT count(*) FROM document_chunks WHERE document_id = '" + id + "'")) {
          rs.next();
          assertThat(rs.getInt(1)).isZero();
        }
      }
    }
  }

  @Test
  void indexesExist() throws Exception {
    try (Connection c = app();
        Statement st = c.createStatement();
        ResultSet rs = st.executeQuery("SELECT indexname, indexdef FROM pg_indexes")) {
      List<String> names = new ArrayList<>();
      String embeddingDef = "";
      while (rs.next()) {
        names.add(rs.getString(1));
        if (rs.getString(1).equals("idx_document_chunks_embedding")) {
          embeddingDef = rs.getString(2);
        }
      }
      assertThat(names)
          .contains(
              "idx_document_chunks_document_id",
              "idx_document_chunks_embedding",
              "idx_quarantined_chunks_ingestion_audit_record_id",
              "idx_quarantined_chunks_document_id",
              "idx_quarantined_chunks_created_at",
              "idx_ingestion_audit_records_created_at");
      assertThat(embeddingDef).contains("hnsw").contains("vector_cosine_ops");
    }
  }

  @Test
  void documentNameIsUnique() throws Exception {
    try (Connection c = app()) {
      String name = "unique-" + UUID.randomUUID();
      insertDocument(c, name);
      assertThatThrownBy(() -> insertDocument(c, name))
          .satisfies(t -> assertThat(sqlState(t)).isEqualTo("23505"));
    }
  }

  @Test
  void auditDecisionIsConstrained() throws Exception {
    try (Connection c = app();
        Statement st = c.createStatement()) {
      assertThatThrownBy(() ->
              st.executeUpdate(
                  "INSERT INTO ingestion_audit_records (request_id, connector_id, decision,"
                      + " document_flags, chunk_flag_counts, redaction_counts,"
                      + " stored_chunk_count, quarantined_chunk_count, latency_ms) VALUES"
                      + " ('r', 'c', 'MAYBE', '{}', '{}', '{}', 0, 0, 0)"))
          .satisfies(t -> assertThat(sqlState(t)).isEqualTo("23514"));
    }
  }

  @Test
  void readonlyRoleCanSelectButNotWrite() throws Exception {
    try (Connection c =
            connect(PgvectorTestDatabase.READONLY_USER, PgvectorTestDatabase.READONLY_PASSWORD);
        Statement st = c.createStatement()) {
      for (String table :
          List.of(
              "documents", "document_chunks", "quarantined_chunks", "ingestion_audit_records")) {
        try (ResultSet rs = st.executeQuery("SELECT count(*) FROM " + table)) {
          assertThat(rs.next()).isTrue();
        }
      }
      assertThatThrownBy(() -> st.executeUpdate("DELETE FROM documents"))
          .satisfies(t -> assertThat(sqlState(t)).isEqualTo("42501"));
      assertThatThrownBy(() ->
              st.executeUpdate(
                  "INSERT INTO documents (name, sha256, media_type, chunk_count,"
                      + " quarantined_chunk_count, last_ingested_at) VALUES ('x','x','x',0,0,now())"))
          .satisfies(t -> assertThat(sqlState(t)).isEqualTo("42501"));
    }
  }

  @Test
  void undoScriptsReverseTheMigrations() throws Exception {
    PgvectorTestDatabase own = PgvectorTestDatabase.startNew();
    try {
      Flyway.configure()
          .dataSource(
              own.jdbcUrl("rag"), PgvectorTestDatabase.APP_USER, PgvectorTestDatabase.APP_PASSWORD)
          .load()
          .migrate();
      try (Connection c =
              DriverManager.getConnection(
                  own.jdbcUrl("rag"),
                  PgvectorTestDatabase.APP_USER,
                  PgvectorTestDatabase.APP_PASSWORD);
          Statement st = c.createStatement()) {
        for (String undo :
            List.of(
                "U5__create_ingestion_audit_records.sql",
                "U4__create_quarantined_chunks.sql",
                "U3__create_document_chunks.sql",
                "U2__create_documents.sql")) {
          st.execute(read("db/undo/" + undo));
        }
        try (ResultSet rs =
            st.executeQuery(
                "SELECT count(*) FROM information_schema.tables WHERE table_name IN"
                    + " ('documents','document_chunks','quarantined_chunks',"
                    + "'ingestion_audit_records')")) {
          rs.next();
          assertThat(rs.getInt(1)).isZero();
        }
        try (ResultSet rs =
            st.executeQuery("SELECT count(*) FROM pg_extension WHERE extname='vector'")) {
          rs.next();
          assertThat(rs.getInt(1)).isEqualTo(1);
        }
      }
    } finally {
      own.stop();
    }
  }

  private static String read(String path) throws IOException {
    return new String(
        new ClassPathResource(path).getInputStream().readAllBytes(), StandardCharsets.UTF_8);
  }
}
