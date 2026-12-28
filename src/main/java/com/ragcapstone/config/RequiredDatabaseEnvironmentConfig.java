package com.ragcapstone.config;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;

/**
 * The database settings have no fallback values. When one of the variables is unset its placeholder
 * cannot be resolved, so fail before any bean is created and name the variable. The mcp profile
 * reads the same settings from its own variables (read-only role), so it has its own map.
 */
@Configuration(proxyBeanMethods = false)
public class RequiredDatabaseEnvironmentConfig {

  private static final Map<String, String> REQUIRED = new LinkedHashMap<>();
  private static final Map<String, String> REQUIRED_MCP = new LinkedHashMap<>();

  static {
    REQUIRED.put("spring.datasource.url", "DB_URL");
    REQUIRED.put("spring.datasource.username", "DB_USERNAME");
    REQUIRED.put("spring.datasource.password", "DB_PASSWORD");
    REQUIRED_MCP.put("spring.datasource.url", "DB_URL");
    REQUIRED_MCP.put("spring.datasource.username", "MCP_DB_USERNAME");
    REQUIRED_MCP.put("spring.datasource.password", "MCP_DB_PASSWORD");
  }

  @Bean
  @Profile("!mcp")
  static BeanFactoryPostProcessor requiredDatabaseEnvironment(Environment environment) {
    return check(environment, REQUIRED);
  }

  @Bean
  @Profile("mcp")
  static BeanFactoryPostProcessor requiredMcpDatabaseEnvironment(Environment environment) {
    return check(environment, REQUIRED_MCP);
  }

  private static BeanFactoryPostProcessor check(
      Environment environment, Map<String, String> required) {
    return beanFactory ->
        required.forEach((property, variable) -> {
          if (isMissing(environment, property)) {
            throw new MissingEnvironmentVariableException(variable);
          }
        });
  }

  private static boolean isMissing(Environment environment, String property) {
    try {
      String value = environment.getProperty(property);
      return value == null || value.isBlank();
    } catch (IllegalArgumentException unresolvedPlaceholder) {
      return true;
    }
  }
}
