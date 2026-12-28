package com.ragcapstone;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragcapstone.support.AppModeIntegrationTest;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

class ActuatorHealthTest extends AppModeIntegrationTest {

  @Autowired JdbcTemplate jdbc;

  @Test
  void healthIsUpWithExactlyStatus() throws Exception {
    Integer migrated =
        jdbc.queryForObject(
            "SELECT count(*) FROM flyway_schema_history WHERE version = '1' AND success",
            Integer.class);
    assertThat(migrated).isEqualTo(1);
    List<String> extensions = jdbc.queryForList("SELECT extname FROM pg_extension", String.class);
    assertThat(extensions).contains("vector");

    ResponseEntity<String> response = rest.getForEntity("/actuator/health", String.class);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    JsonNode body = new ObjectMapper().readTree(response.getBody());
    assertThat(body).isEqualTo(new ObjectMapper().readTree("{\"status\":\"UP\"}"));
  }
}
