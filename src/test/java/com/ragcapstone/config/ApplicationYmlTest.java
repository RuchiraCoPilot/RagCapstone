package com.ragcapstone.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

class ApplicationYmlTest {

  private static final ClassPathResource YML = new ClassPathResource("application.yml");

  /** The first document, which applies to every profile. */
  private static PropertySource<?> firstDocument() throws IOException {
    List<PropertySource<?>> docs = new YamlPropertySourceLoader().load("application", YML);
    return docs.get(0);
  }

  private static String raw() throws IOException {
    return new String(YML.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
  }

  @Test
  void modelSettingsComeFromYaml() throws IOException {
    PropertySource<?> p = firstDocument();
    assertThat(p.getProperty("spring.ai.google.genai.chat.options.model"))
        .isEqualTo("gemini-2.5-flash");
    assertThat(p.getProperty("spring.ai.google.genai.chat.options.temperature")).isEqualTo(0.1);
    assertThat(p.getProperty("spring.ai.google.genai.embedding.text.options.model"))
        .isEqualTo("gemini-embedding-001");
    assertThat(p.getProperty("spring.ai.google.genai.embedding.text.options.dimensions"))
        .isEqualTo(768);
  }

  @Test
  void databaseSettingsHaveNoFallbackValues() throws IOException {
    String text = raw();
    assertThat(text).contains("${DB_URL}").contains("${DB_USERNAME}").contains("${DB_PASSWORD}");
    assertThat(text)
        .doesNotContain("${DB_URL:")
        .doesNotContain("${DB_USERNAME:")
        .doesNotContain("${DB_PASSWORD:");
    long geminiDefaults = text.lines().filter(l -> l.contains("${GEMINI_API_KEY:}")).count();
    assertThat(geminiDefaults).isEqualTo(2);
    assertThat(text.lines().filter(l -> l.contains("GEMINI_API_KEY")).count()).isEqualTo(2);
  }

  @Test
  void hardeningSettingsArePresent() throws IOException {
    PropertySource<?> p = firstDocument();
    assertThat(p.getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("validate");
    assertThat(p.getProperty("spring.jackson.deserialization.fail-on-unknown-properties"))
        .isEqualTo(true);
    assertThat(p.getProperty("server.address")).isEqualTo("127.0.0.1");
    assertThat(p.getProperty("server.server-header")).isEqualTo("");
    assertThat(p.getProperty("management.endpoints.web.exposure.include")).isEqualTo("health");
  }
}
