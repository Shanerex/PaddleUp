package com.paddleup.packs.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.paddleup.packs.dto.CareerFieldDto;
import com.paddleup.packs.dto.CareerFormatDto;
import com.paddleup.packs.dto.CareerGroupDto;
import com.paddleup.packs.dto.CareerPlayedDto;
import com.paddleup.packs.dto.CareerRecordDto;
import com.paddleup.packs.dto.CareerStatsBlockDto;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** AC-3: the server picks the first format in the pack's priority that the player has. */
class CareerStatsPickerTest {

  private static final CareerStatsBlockDto BLOCK =
      new CareerStatsBlockDto(
          List.of(
              new CareerFormatDto("f1", "One"),
              new CareerFormatDto("f2", "Two"),
              new CareerFormatDto("f3", "Three")),
          List.of(
              new CareerGroupDto(
                  "g1",
                  "First",
                  List.of(new CareerFieldDto("a", "A"), new CareerFieldDto("b", "B"))),
              new CareerGroupDto("g2", "Second", List.of(new CareerFieldDto("a", "A")))),
          "none",
          "{format}",
          new CareerPlayedDto("p", "{n}", "{n}"));

  private static CareerRecordDto record(Integer played, Map<String, Map<String, String>> groups) {
    return new CareerRecordDto(played, groups);
  }

  @Test
  void theFirstFormatInPackPriorityWinsWhateverTheOrderOfTheRecords() {
    var career = new LinkedHashMap<String, CareerRecordDto>();
    career.put("f3", record(5, Map.of("g1", Map.of("a", "3"))));
    career.put("f2", record(9, Map.of("g1", Map.of("a", "2"))));

    var picked = CareerStatsPicker.pick(BLOCK, career).orElseThrow();

    assertThat(picked.format()).isEqualTo("f2");
    assertThat(picked.played()).isEqualTo(9);
  }

  @Test
  void valuesComeInPackOrderAndAGroupWithNoValuesIsLeftOut() {
    var groups = new LinkedHashMap<String, Map<String, String>>();
    groups.put("g2", Map.of());
    groups.put("g1", new LinkedHashMap<>(Map.of("b", "2", "a", "1")));

    var picked = CareerStatsPicker.pick(BLOCK, Map.of("f1", record(null, groups))).orElseThrow();

    assertThat(picked.played()).isNull();
    assertThat(picked.groups()).hasSize(1);
    assertThat(picked.groups().get(0).id()).isEqualTo("g1");
    assertThat(picked.groups().get(0).values())
        .extracting(v -> v.id() + "=" + v.value())
        .containsExactly("a=1", "b=2");
  }

  @Test
  void aFormatWithNoValuesIsSkippedForTheNextOne() {
    var career =
        Map.of(
            "f1", record(30, Map.of("g1", Map.of())),
            "f2", record(null, Map.of("g2", Map.of("a", "7"))));

    var picked = CareerStatsPicker.pick(BLOCK, career).orElseThrow();

    assertThat(picked.format()).isEqualTo("f2");
    assertThat(picked.groups()).extracting(g -> g.id()).containsExactly("g2");
  }

  @Test
  void aFormatTheBlockDoesNotDeclareIsIgnored() {
    var career = Map.of("old", record(1, Map.of("g1", Map.of("a", "1"))));

    assertThat(CareerStatsPicker.pick(BLOCK, career)).isEmpty();
  }

  @Test
  void valuesForAFieldTheBlockDoesNotDeclareAreDropped() {
    var career = Map.of("f1", record(1, Map.of("g1", Map.of("zz", "1"), "g2", Map.of("a", "4"))));

    var picked = CareerStatsPicker.pick(BLOCK, career).orElseThrow();

    assertThat(picked.groups()).extracting(g -> g.id()).containsExactly("g2");
  }

  @Test
  void noCareerOrNoBlockPicksNothing() {
    assertThat(CareerStatsPicker.pick(BLOCK, Map.of())).isEmpty();
    assertThat(CareerStatsPicker.pick(BLOCK, null)).isEmpty();
    assertThat(
            CareerStatsPicker.pick(null, Map.of("f1", record(1, Map.of("g1", Map.of("a", "1"))))))
        .isEmpty();
  }
}
