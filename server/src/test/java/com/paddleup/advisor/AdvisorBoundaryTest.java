package com.paddleup.advisor;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * FR-123 (upcoming-lots AC-5): managers may see the set order and what is still to come, the
 * advisor never does. No class in the advisor module may mention the upcoming list, its dto or
 * builder, or the auction state dto that carries it (which also holds the next lot and the unsold
 * pool). The scan reads the advisor main sources as text, so an import, a fully qualified name or a
 * field access all count.
 */
class AdvisorBoundaryTest {

  private static final Path ADVISOR = Path.of("src/main/java/com/paddleup/advisor");

  /** Names the advisor must not use: the list, its row, its builder and the state that holds it. */
  private static final Pattern FORBIDDEN =
      Pattern.compile("\\w*(upcoming|AuctionStateDto)\\w*", Pattern.CASE_INSENSITIVE);

  /** One line per advisor file that names the upcoming list or the state dto. */
  static List<String> violations(Path root) throws IOException {
    var found = new ArrayList<String>();
    try (Stream<Path> files = Files.walk(root)) {
      for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
        var m = FORBIDDEN.matcher(Files.readString(file));
        while (m.find()) {
          found.add(root.relativize(file) + " uses " + m.group());
        }
      }
    }
    return found;
  }

  @Test
  void noAdvisorClassReferencesTheUpcomingListOrTheStateThatCarriesIt() throws IOException {
    assertThat(ADVISOR).isDirectory();
    assertThat(violations(ADVISOR)).isEmpty();
  }

  @Test
  void theScanCatchesAnImportAFieldAndAQualifiedUse(@TempDir Path dir) throws IOException {
    Path service = Files.createDirectories(dir.resolve("service"));
    Files.writeString(
        service.resolve("Leaky.java"),
        """
        package com.paddleup.advisor.service;
        import com.paddleup.auction.dto.UpcomingLotDto;
        class Leaky {
          com.paddleup.auction.dto.AuctionStateDto state;
          Object peek(java.util.Map<String, Object> m) { return m.get("upcomingLastSet"); }
        }
        """);
    Files.writeString(service.resolve("Clean.java"), "package x; class Clean {}");

    assertThat(violations(dir))
        .containsExactly(
            "service/Leaky.java uses UpcomingLotDto",
            "service/Leaky.java uses AuctionStateDto",
            "service/Leaky.java uses upcomingLastSet");
  }

  @Test
  void theScanSeesTheAdvisorModule() throws IOException {
    try (Stream<Path> files = Files.walk(ADVISOR)) {
      assertThat(files.filter(f -> f.toString().endsWith(".java")).count()).isPositive();
    }
  }
}
