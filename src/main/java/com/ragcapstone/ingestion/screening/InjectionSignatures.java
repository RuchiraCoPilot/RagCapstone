package com.ragcapstone.ingestion.screening;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/**
 * The versioned injection signature library, loaded from {@code
 * security/injection-signatures-v1.yml}.
 */
@Component
public class InjectionSignatures {

  private static final String RESOURCE = "security/injection-signatures-v1.yml";

  /**
   * One signature: a stable ID, a category and a compiled pattern. A {@code lineAware} pattern is
   * matched on a copy that keeps line breaks (as {@code \n}) instead of collapsing them to spaces.
   */
  public record Signature(String id, String category, Pattern pattern, boolean lineAware) {}

  private final String version;
  private final List<Signature> signatures;

  public InjectionSignatures() {
    try (InputStream in = new ClassPathResource(RESOURCE).getInputStream()) {
      Map<String, Object> root = new Yaml(new SafeConstructor(new LoaderOptions())).load(in);
      this.version = String.valueOf(root.get("version"));
      this.signatures = parse(root.get("signatures"));
    } catch (IOException | RuntimeException e) {
      throw new IllegalStateException("Cannot load the signature library " + RESOURCE);
    }
  }

  public String version() {
    return version;
  }

  public List<Signature> signatures() {
    return signatures;
  }

  private static List<Signature> parse(Object raw) {
    List<?> entries = (List<?>) raw;
    return entries.stream().map(InjectionSignatures::toSignature).toList();
  }

  private static Signature toSignature(Object entry) {
    Map<?, ?> map = (Map<?, ?>) entry;
    Pattern pattern =
        Pattern.compile(
            String.valueOf(map.get("pattern")), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    return new Signature(
        String.valueOf(map.get("id")),
        String.valueOf(map.get("category")),
        pattern,
        Boolean.TRUE.equals(map.get("lineAware")));
  }
}
