package com.ragcapstone.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** Runs the built application jar in a child JVM, the way a developer would. */
public final class JarProcess {

  public record Result(int exitCode, String output) {}

  private static final Path JAR = Path.of("target", "ragcapstone.jar");
  private static final long TIMEOUT_SECONDS = 90;

  private JarProcess() {}

  public static Result run(Map<String, String> env, String... args) {
    if (!Files.exists(JAR)) {
      throw new IllegalStateException(
          JAR + " does not exist: run through './mvnw verify' so the jar is built first");
    }
    List<String> command = new ArrayList<>();
    command.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
    command.add("-jar");
    command.add(JAR.toString());
    command.addAll(List.of(args));

    ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true);
    builder.environment().remove("GEMINI_API_KEY");
    builder.environment().remove("RAG_API_KEY");
    builder.environment().putAll(env);
    try {
      Process process = builder.start();
      process.getOutputStream().close();
      byte[][] captured = new byte[1][];
      Thread reader =
          new Thread(() -> {
            try {
              captured[0] = process.getInputStream().readAllBytes();
            } catch (IOException e) {
              captured[0] = new byte[0];
            }
          });
      reader.start();
      if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
        process.destroyForcibly();
        reader.join(5000);
        throw new AssertionError(
            "process did not finish within "
                + TIMEOUT_SECONDS
                + " s; output so far: "
                + new String(
                    captured[0] == null ? new byte[0] : captured[0], StandardCharsets.UTF_8));
      }
      reader.join(5000);
      return new Result(
          process.exitValue(),
          new String(captured[0] == null ? new byte[0] : captured[0], StandardCharsets.UTF_8));
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }
}
