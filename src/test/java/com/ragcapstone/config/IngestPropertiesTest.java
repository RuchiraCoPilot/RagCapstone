package com.ragcapstone.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class IngestPropertiesTest {

  static final String KEY_40 = "k".repeat(40);

  private static final String[] DEFAULTS = {
    "rag.ingest.api-key=" + KEY_40,
    "rag.ingest.connector-id=http-upload",
    "rag.ingest.rate-limit-per-minute=10",
    "rag.ingest.rate-limit-max-identities=10000",
    "rag.ingest.max-documents=500",
    "rag.ingest.transaction-timeout=120s",
    "rag.embedding.batch-size=100",
    "rag.embedding.retry.max-retries=3",
    "rag.embedding.retry.initial-backoff=1s",
    "rag.embedding.retry.multiplier=2",
    "rag.embedding.retry.max-backoff=4s",
    "rag.retention.quarantined-chunks=30d",
    "rag.retention.audit-records=90d",
    "rag.retention.cron=0 30 3 * * *",
    "rag.retention.batch-size=1000"
  };

  private static ApplicationContextRunner runner(String... overrides) {
    String[] all = new String[DEFAULTS.length + overrides.length];
    System.arraycopy(DEFAULTS, 0, all, 0, DEFAULTS.length);
    System.arraycopy(overrides, 0, all, DEFAULTS.length, overrides.length);
    return new ApplicationContextRunner()
        .withUserConfiguration(IngestConfig.class, EmbeddingConfig.class)
        .withPropertyValues(all);
  }

  private static Throwable root(Throwable t) {
    Throwable r = t;
    while (r.getCause() != null) {
      r = r.getCause();
    }
    return r;
  }

  @Test
  void defaultsBind() {
    runner()
        .run(ctx -> {
          assertThat(ctx).hasNotFailed();
          IngestProperties i = ctx.getBean(IngestProperties.class);
          assertThat(i.apiKey()).isEqualTo(KEY_40);
          assertThat(i.connectorId()).isEqualTo("http-upload");
          assertThat(i.rateLimitPerMinute()).isEqualTo(10);
          assertThat(i.rateLimitMaxIdentities()).isEqualTo(10000);
          assertThat(i.maxDocuments()).isEqualTo(500);
          assertThat(i.transactionTimeout()).isEqualTo(Duration.ofSeconds(120));
          EmbeddingProperties e = ctx.getBean(EmbeddingProperties.class);
          assertThat(e.batchSize()).isEqualTo(100);
          assertThat(e.retry().maxRetries()).isEqualTo(3);
          assertThat(e.retry().initialBackoff()).isEqualTo(Duration.ofSeconds(1));
          assertThat(e.retry().multiplier()).isEqualTo(2.0);
          assertThat(e.retry().maxBackoff()).isEqualTo(Duration.ofSeconds(4));
          RetentionProperties r = ctx.getBean(RetentionProperties.class);
          assertThat(r.quarantinedChunks()).isEqualTo(Duration.ofDays(30));
          assertThat(r.auditRecords()).isEqualTo(Duration.ofDays(90));
          assertThat(r.cron()).isEqualTo("0 30 3 * * *");
          assertThat(r.batchSize()).isEqualTo(1000);
          assertThat(ctx.getBean(java.time.Clock.class)).isNotNull();
        });
  }

  @Test
  void blankOrShortKeyFailsNamingTheProperty() {
    for (String key : new String[] {"", "k".repeat(31)}) {
      runner("rag.ingest.api-key=" + key)
          .run(ctx -> {
            assertThat(ctx).hasFailed();
            assertThat(root(ctx.getStartupFailure()).getMessage()).contains("rag.ingest");
          });
    }
  }

  @Test
  void invalidValuesFail() {
    String[] bad = {
      "rag.embedding.batch-size=0",
      "rag.embedding.batch-size=101",
      "rag.ingest.rate-limit-per-minute=0",
      "rag.ingest.max-documents=0",
      "rag.ingest.transaction-timeout=0s",
      "rag.embedding.retry.multiplier=0.5"
    };
    for (String value : bad) {
      runner(value).run(ctx -> assertThat(ctx).as(value).hasFailed());
    }
  }

  @Test
  void nonLoopbackMcpUrlFails() {
    ApplicationContextRunner mcp =
        new ApplicationContextRunner().withUserConfiguration(McpClientConfig.class);
    mcp.withPropertyValues(
            "spring.profiles.active=mcp",
            "rag.mcp.app-base-url=http://example.com:8080",
            "rag.mcp.smoke-test-timeout=120s")
        .run(ctx -> assertThat(ctx).hasFailed());
    for (String url : new String[] {"http://127.0.0.1:8080", "http://localhost:8080"}) {
      mcp.withPropertyValues(
              "spring.profiles.active=mcp",
              "rag.mcp.app-base-url=" + url,
              "rag.mcp.smoke-test-timeout=120s")
          .run(ctx -> {
            assertThat(ctx).hasNotFailed();
            assertThat(ctx.getBean(McpProperties.class).appBaseUrl()).isEqualTo(url);
          });
    }
  }
}
