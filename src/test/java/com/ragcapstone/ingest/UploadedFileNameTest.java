package com.ragcapstone.ingest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.ragcapstone.error.ValidationError;
import org.junit.jupiter.api.Test;

class UploadedFileNameTest {

  @Test
  void stripsPathsAndNormalizesToNfc() {
    assertThat(UploadedFileName.normalize("C:\\docs\\a.pdf")).isEqualTo("a.pdf");
    assertThat(UploadedFileName.normalize("../../tmp/a.pdf")).isEqualTo("a.pdf");
    assertThat(UploadedFileName.normalize("..\\..\\a.pdf")).isEqualTo("a.pdf");
    assertThat(UploadedFileName.normalize("re\u0301sume\u0301.pdf"))
        .isEqualTo("r\u00e9sum\u00e9.pdf");
  }

  @Test
  void rejectsBlankLongAndControlCharacterNames() {
    for (String bad :
        new String[] {null, "", "  ", "/", "a".repeat(252) + ".pdf", "a\u0000.pdf", "a\n.pdf"}) {
      assertThatThrownBy(() -> UploadedFileName.normalize(bad))
          .as("name %s", bad)
          .isInstanceOf(ValidationError.class);
    }
    assertThat(UploadedFileName.normalize("a".repeat(251) + ".pdf")).hasSize(255);
  }
}
