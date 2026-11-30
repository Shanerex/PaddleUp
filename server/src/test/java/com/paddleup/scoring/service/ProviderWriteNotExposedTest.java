package com.paddleup.scoring.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** AC-12: putProviderStats has no REST route and is not callable from another package. */
class ProviderWriteNotExposedTest {

  @Test
  void theMethodIsPackagePrivate() throws Exception {
    Method m =
        MatchStatsService.class.getDeclaredMethod(
            "putProviderStats", java.util.UUID.class, String.class, java.util.List.class);

    assertThat(Modifier.isPublic(m.getModifiers())).isFalse();
    assertThat(Modifier.isProtected(m.getModifiers())).isFalse();
  }

  @Test
  void noControllerNamesTheMethodOrTheServiceThatHoldsIt() throws IOException {
    try (Stream<Path> files = Files.walk(Path.of("src/main/java/com/paddleup"))) {
      for (Path file : files.filter(f -> f.toString().endsWith("Controller.java")).toList()) {
        assertThat(Files.readString(file))
            .as(file.toString())
            .doesNotContain("putProviderStats")
            .doesNotContain("MatchStatsService");
      }
    }
  }
}
