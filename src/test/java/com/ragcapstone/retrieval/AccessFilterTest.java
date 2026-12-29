package com.ragcapstone.retrieval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragcapstone.error.ValidationError;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class AccessFilterTest {

  @Test
  void accessFilterRejectsNullBlankAndEmptyParts() {
    List<AccessFilter> bad =
        List.of(
            new AccessFilter(null, List.of("internal"), List.of("reader")),
            new AccessFilter("  ", List.of("internal"), List.of("reader")),
            new AccessFilter("local", List.of(), List.of("reader")),
            new AccessFilter("local", List.of("internal"), null),
            new AccessFilter("local", null, List.of("reader")),
            new AccessFilter("local", List.of("internal"), Arrays.asList("reader", " ")),
            new AccessFilter("local", List.of("internal"), Arrays.asList("reader", null)));
    for (AccessFilter f : bad) {
      assertThatThrownBy(f::requireValid)
          .as(f.toString())
          .isInstanceOf(ValidationError.class)
          .hasMessage("The access filter is required.");
    }
    assertThatCode(
            () -> new AccessFilter("local", List.of("internal"), List.of("reader")).requireValid())
        .doesNotThrowAnyException();
    assertThat(bad).isNotEmpty();
  }
}
