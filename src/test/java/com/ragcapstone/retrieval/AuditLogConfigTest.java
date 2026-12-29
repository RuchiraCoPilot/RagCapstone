package com.ragcapstone.retrieval;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

class AuditLogConfigTest {

  private static Document logbackConfig() throws Exception {
    DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
    factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
    return factory
        .newDocumentBuilder()
        .parse(Path.of("src", "main", "resources", "logback-spring.xml").toFile());
  }

  private static String text(Document doc, String tag) {
    NodeList nodes = doc.getElementsByTagName(tag);
    assertThat(nodes.getLength()).as(tag).isEqualTo(1);
    return nodes.item(0).getTextContent().trim();
  }

  @Test
  void auditAppenderKeepsNinetyDaysAndIsNotAdditive() throws Exception {
    Document doc = logbackConfig();
    assertThat(text(doc, "maxHistory")).isEqualTo("90");
    assertThat(text(doc, "totalSizeCap")).isNotBlank();
    assertThat(text(doc, "fileNamePattern")).contains("%d{yyyy-MM-dd}");
    Element include = (Element) doc.getElementsByTagName("include").item(0);
    assertThat(include.getAttribute("resource")).endsWith("defaults.xml");
    Element logger = (Element) doc.getElementsByTagName("logger").item(0);
    assertThat(logger.getAttribute("name")).isEqualTo("ragcapstone.retrieval-audit");
    assertThat(logger.getAttribute("additivity")).isEqualTo("false");
    NodeList refs = logger.getElementsByTagName("appender-ref");
    assertThat(refs.getLength()).isEqualTo(1);
    assertThat(((Element) refs.item(0)).getAttribute("ref")).isEqualTo("RETRIEVAL_AUDIT");
  }

  @Test
  void logsDirectoryIsGitIgnored() throws Exception {
    assertThat(Files.readAllLines(Path.of(".gitignore"))).contains("logs/");
  }
}
