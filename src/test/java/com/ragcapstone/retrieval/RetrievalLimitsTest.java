package com.ragcapstone.retrieval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragcapstone.config.RetrievalProperties;
import com.ragcapstone.error.ValidationError;
import java.util.List;
import org.junit.jupiter.api.Test;

class RetrievalLimitsTest {

  private static final RetrievalProperties PROPS =
      new RetrievalProperties(
          5,
          50,
          0.75,
          512,
          new RetrievalProperties.Access("local", List.of("internal"), List.of("reader")));
  private static final AccessFilter ACCESS =
      new AccessFilter("local", List.of("internal"), List.of("reader"));

  private static RetrievalLimits resolve(Integer topK, Double threshold) {
    return RetrievalLimits.resolve(new RetrievalRequest("q", ACCESS, topK, threshold), PROPS);
  }

  @Test
  void limitsTakeDefaultsForNulls() {
    assertThat(resolve(null, null)).isEqualTo(new RetrievalLimits(5, 0.75));
    assertThat(resolve(7, 0.9)).isEqualTo(new RetrievalLimits(7, 0.9));
  }

  @Test
  void limitsRejectOutOfRangeValues() {
    for (int topK : new int[] {0, 51, -1}) {
      assertThatThrownBy(() -> resolve(topK, null))
          .isInstanceOf(ValidationError.class)
          .hasMessageContaining("topK")
          .hasMessageContaining("1");
    }
    for (double t : new double[] {-0.1, 1.1, Double.NaN}) {
      assertThatThrownBy(() -> resolve(null, t))
          .isInstanceOf(ValidationError.class)
          .hasMessageContaining("similarityThreshold");
    }
    assertThatCode(() -> resolve(50, 0.0)).doesNotThrowAnyException();
    assertThatCode(() -> resolve(1, 1.0)).doesNotThrowAnyException();
  }
}
