package com.ragcapstone.support;

import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;

/** Ingest integration test plus a fake that maps the test question to {@code queryVector()}. */
public abstract class RetrievalIntegrationTest extends IngestIntegrationTest {

  protected RetrievalTestData data;

  @BeforeEach
  void prepareRetrievalData() {
    DataSource appDataSource = jdbc.getDataSource();
    data = new RetrievalTestData(appDataSource);
    fake.mapText(RetrievalTestData.QUERY_TEXT, RetrievalTestData.queryVector());
  }
}
