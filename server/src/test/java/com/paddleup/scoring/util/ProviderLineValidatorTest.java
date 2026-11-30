package com.paddleup.scoring.util;

import static org.assertj.core.api.Assertions.assertThat;

import com.paddleup.packs.dto.StatDto;
import com.paddleup.packs.dto.StatLineDto;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** AC-12: a bad line is refused whole, naming the field and the reason. */
class ProviderLineValidatorTest {

  static final List<StatDto> SCHEMA =
      List.of(
          new StatDto(
              "pts", "Points", "count", List.of("a", "b"), null, null, null, new BigDecimal("50")),
          new StatDto("rate", "Rate", "decimal", List.of()),
          new StatDto("plain", "Plain", "count", List.of()));

  private static StatLineDto line(
      Map<String, BigDecimal> stats, Map<String, Map<String, Integer>> events) {
    return new StatLineDto("p1", stats, events);
  }

  @Test
  void aGoodLineIsNormalisedAndKept() {
    var verdict =
        ProviderLineValidator.check(
            SCHEMA,
            line(
                Map.of("pts", new BigDecimal("12.0"), "rate", new BigDecimal("1.5000")),
                Map.of("pts", Map.of("a", 2))));

    assertThat(verdict.valid()).isTrue();
    assertThat(verdict.stats())
        .containsEntry("pts", new BigDecimal("12"))
        .containsEntry("rate", new BigDecimal("1.5"));
    assertThat(verdict.events().get("pts")).containsEntry("a", new BigDecimal("2"));
  }

  @Test
  void anUnknownStatOrEventTypeNamesItsField() {
    var stat = ProviderLineValidator.check(SCHEMA, line(Map.of("nope", BigDecimal.ONE), Map.of()));
    var type = ProviderLineValidator.check(SCHEMA, line(Map.of(), Map.of("pts", Map.of("zz", 1))));
    var eventStat =
        ProviderLineValidator.check(SCHEMA, line(Map.of(), Map.of("gone", Map.of("a", 1))));

    assertThat(stat.reason()).isEqualTo("unknown_stat");
    assertThat(stat.field()).isEqualTo("nope");
    assertThat(type.reason()).isEqualTo("unknown_event_type");
    assertThat(type.field()).isEqualTo("pts/zz");
    assertThat(eventStat.reason()).isEqualTo("unknown_stat");
    assertThat(eventStat.field()).isEqualTo("gone");
  }

  @Test
  void aNegativeOverMaxOverFourDecimalOrFractionalCountIsRefused() {
    assertThat(check("plain", "-1")).containsExactly("below_min", "plain");
    assertThat(check("pts", "51")).containsExactly("above_max", "pts");
    assertThat(check("rate", "0.12345")).containsExactly("too_many_decimals", "rate");
    assertThat(check("plain", "1.5")).containsExactly("not_whole", "plain");
    assertThat(check("plain", "1000001")).containsExactly("above_max", "plain");
  }

  @Test
  void aBadEventCountIsRefusedWithTheStatSlashType() {
    var verdict =
        ProviderLineValidator.check(SCHEMA, line(Map.of(), Map.of("pts", Map.of("a", 51))));

    assertThat(verdict.reason()).isEqualTo("above_max");
    assertThat(verdict.field()).isEqualTo("pts/a");
  }

  @Test
  void theFirstBadFieldInStatOrderIsNamed() {
    var verdict =
        ProviderLineValidator.check(
            SCHEMA,
            line(Map.of("rate", new BigDecimal("-1"), "plain", new BigDecimal("-1")), Map.of()));

    assertThat(verdict.field()).isEqualTo("plain");
  }

  private static List<String> check(String stat, String value) {
    var verdict =
        ProviderLineValidator.check(SCHEMA, line(Map.of(stat, new BigDecimal(value)), Map.of()));
    return List.of(verdict.reason(), verdict.field());
  }
}
