package com.paddleup.advisor;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Lot timer AC-14: the advisor never reads an auction timer, a deadline or the auction config, so
 * no advisor input or output can carry timer data and no lifeline can move a clock.
 */
class AdvisorTimerIsolationTest {

  private static final Path ADVISOR = Path.of("src/main/java/com/paddleup/advisor");

  private static final Pattern TIMER_READ =
      Pattern.compile(
          "lotSeconds|openLotSeconds|gapSeconds|nextLotNo|nextOpenAt|AuctionConfigDto|"
              + "\\.deadline\\(\\)|\\bdeadline\\b|LOT_TIMER|lot_timer|Control\\.Action");

  @Test
  void theAdvisorPackageReadsNoAuctionTimerFieldOrConfig() throws IOException {
    List<String> hits;
    try (Stream<Path> files = Files.walk(ADVISOR)) {
      hits =
          files
              .filter(p -> p.toString().endsWith(".java"))
              .flatMap(
                  p -> {
                    try {
                      String text = Files.readString(p);
                      return TIMER_READ.matcher(text).find()
                          ? Stream.of(p.toString())
                          : Stream.empty();
                    } catch (IOException e) {
                      throw new IllegalStateException(e);
                    }
                  })
              .toList();
    }

    assertThat(ADVISOR).isDirectory();
    assertThat(hits).as("advisor sources that mention an auction timer").isEmpty();
  }
}
