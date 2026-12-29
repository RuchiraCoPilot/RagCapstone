package com.ragcapstone.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class RetrievalPropertiesTest {

  private static final List<String> DEFAULTS =
      List.of(
          "rag.retrieval.top-k=5",
          "rag.retrieval.max-top-k=50",
          "rag.retrieval.similarity-threshold=0.75",
          "rag.retrieval.max-query-tokens=512",
          "rag.retrieval.access.tenant-id=local",
          "rag.retrieval.access.sensitivity-labels[0]=internal",
          "rag.retrieval.access.roles[0]=reader");

  private static ApplicationContextRunner runner(String... overrides) {
    List<String> all = new ArrayList<>(DEFAULTS);
    List<String> replaced = new ArrayList<>();
    for (String o : overrides) {
      String key = o.substring(0, o.indexOf('='));
      all.removeIf(d -> d.startsWith(key + "=") || d.startsWith(key + "["));
      replaced.add(o);
    }
    all.addAll(replaced);
    return new ApplicationContextRunner()
        .withUserConfiguration(RetrievalConfig.class)
        .withPropertyValues(all.toArray(String[]::new));
  }

  private static String messages(Throwable t) {
    StringBuilder sb = new StringBuilder();
    for (Throwable r = t; r != null; r = r.getCause()) {
      sb.append(r.getMessage()).append(' ');
    }
    return sb.toString();
  }

  @Test
  void defaultsBind() {
    runner()
        .run(ctx -> {
          assertThat(ctx).hasNotFailed();
          RetrievalProperties p = ctx.getBean(RetrievalProperties.class);
          assertThat(p.topK()).isEqualTo(5);
          assertThat(p.maxTopK()).isEqualTo(50);
          assertThat(p.similarityThreshold()).isEqualTo(0.75);
          assertThat(p.maxQueryTokens()).isEqualTo(512);
          assertThat(p.access().tenantId()).isEqualTo("local");
          assertThat(p.access().sensitivityLabels()).containsExactly("internal");
          assertThat(p.access().roles()).containsExactly("reader");
        });
  }

  @Test
  void invalidValuesFailStartupNamingTheProperty() {
    String[][] cases = {
      {"rag.retrieval.top-k=0", "top-k"},
      {"rag.retrieval.max-top-k=0", "max-top-k"},
      {"rag.retrieval.similarity-threshold=-0.1", "similarity-threshold"},
      {"rag.retrieval.similarity-threshold=1.1", "similarity-threshold"},
      {"rag.retrieval.max-query-tokens=0", "max-query-tokens"},
      {"rag.retrieval.access.tenant-id=", "tenantId"},
      {"rag.retrieval.access.sensitivity-labels[0]=", "sensitivityLabels"},
      {"rag.retrieval.access.roles[0]=", "roles"}
    };
    for (String[] c : cases) {
      runner(c[0])
          .run(ctx -> {
            assertThat(ctx).as(c[0]).hasFailed();
            assertThat(messages(ctx.getStartupFailure())).as(c[0]).contains(c[1]);
          });
    }
  }

  @Test
  void topKAboveMaxFails() {
    runner("rag.retrieval.top-k=51")
        .run(ctx -> {
          assertThat(ctx).hasFailed();
          assertThat(messages(ctx.getStartupFailure()))
              .contains("rag.retrieval.top-k")
              .contains("rag.retrieval.max-top-k");
        });
  }
}
