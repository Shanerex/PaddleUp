package com.paddleup.packs.dto;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class StatSheetDtoTest {

  @Test
  void theShortConstructorMeansCompletedWithNoFinishTime() {
    var sheet = new StatSheetDto("m1", List.of());

    assertThat(sheet.completed()).isTrue();
    assertThat(sheet.completedAt()).isNull();
  }

  @Test
  void aNotCompletedSheetKeepsItsFlagAndFinishTime() {
    Instant at = Instant.parse("2027-04-01T18:00:00Z");

    var done = new StatSheetDto("m1", null, true, at);
    var open = new StatSheetDto("m2", List.of(), false, null);

    assertThat(done.lines()).isEmpty();
    assertThat(done.completedAt()).isEqualTo(at);
    assertThat(open.completed()).isFalse();
  }
}
