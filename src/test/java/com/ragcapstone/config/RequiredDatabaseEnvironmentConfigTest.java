package com.ragcapstone.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.boot.diagnostics.FailureAnalysis;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.mock.env.MockPropertySource;

class RequiredDatabaseEnvironmentConfigTest {

  private static void check(MockPropertySource source) {
    StandardEnvironment env = new StandardEnvironment();
    env.getPropertySources().addFirst(source);
    BeanFactoryPostProcessor check =
        RequiredDatabaseEnvironmentConfig.requiredDatabaseEnvironment(env);
    check.postProcessBeanFactory(new DefaultListableBeanFactory());
  }

  private static MockPropertySource complete() {
    return new MockPropertySource()
        .withProperty("spring.datasource.url", "jdbc:postgresql://h/rag")
        .withProperty("spring.datasource.username", "u")
        .withProperty("spring.datasource.password", "p");
  }

  @Test
  void allVariablesPresentPasses() {
    assertThatCode(() -> check(complete())).doesNotThrowAnyException();
  }

  @Test
  void unresolvedPasswordPlaceholderNamesDbPassword() {
    MockPropertySource source =
        complete().withProperty("spring.datasource.password", "${DB_PASSWORD}");
    assertThatThrownBy(() -> check(source))
        .isInstanceOf(MissingEnvironmentVariableException.class)
        .hasMessage("DB_PASSWORD environment variable is not set.");
  }

  @Test
  void blankUsernameNamesDbUsername() {
    MockPropertySource source = complete().withProperty("spring.datasource.username", "  ");
    assertThatThrownBy(() -> check(source))
        .isInstanceOf(MissingEnvironmentVariableException.class)
        .hasMessage("DB_USERNAME environment variable is not set.");
  }

  @Test
  void mcpProfileNamesTheMcpUsernameVariable() {
    MockPropertySource source =
        complete().withProperty("spring.datasource.username", "${MCP_DB_USERNAME}");
    StandardEnvironment env = new StandardEnvironment();
    env.getPropertySources().addFirst(source);
    BeanFactoryPostProcessor check =
        RequiredDatabaseEnvironmentConfig.requiredMcpDatabaseEnvironment(env);
    assertThatThrownBy(() -> check.postProcessBeanFactory(new DefaultListableBeanFactory()))
        .isInstanceOf(MissingEnvironmentVariableException.class)
        .hasMessage("MCP_DB_USERNAME environment variable is not set.");
  }

  @Test
  void analyzerNamesTheVariableAndNeverAValue() {
    FailureAnalysis analysis =
        new MissingEnvironmentVariableFailureAnalyzer()
            .analyze(new MissingEnvironmentVariableException("DB_URL"));
    assertThat(analysis.getDescription()).isEqualTo("DB_URL environment variable is not set.");
    assertThat(analysis.getAction()).isEqualTo("Set DB_URL before starting the application.");
  }
}
