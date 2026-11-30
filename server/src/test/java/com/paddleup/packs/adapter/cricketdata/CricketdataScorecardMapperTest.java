package com.paddleup.packs.adapter.cricketdata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.paddleup.packs.dto.FixtureDto;
import com.paddleup.packs.dto.StatLineDto;
import com.paddleup.packs.dto.StatSheetDto;
import com.paddleup.packs.exception.AdapterCallException;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/** AC-1: the pure mapper turns the recorded provider JSON into the pack's stat schema. */
class CricketdataScorecardMapperTest {

  private static final ObjectMapper JSON = new ObjectMapper();
  static final String MATCH = "2ccadc74-616d-40d4-9931-d03a39313ada";
  static final String AINNA = "f4201c2d-8546-4e08-aa4a-ed27e0b951d3";
  static final String NUR_ALIYA = "6b39ab14-e55e-4524-b0e7-7ee925197cf1";
  static final String SUWANDEWI = "6c128663-a055-4a11-8114-33ee603e89de";
  static final String DARA = "0ddc3e6f-6279-49c7-a81e-8ec6a333a606";
  static final String ELEESA = "1d7f71c1-7bb6-4140-9982-91f17e36e3de";
  static final String RAHMAWATI = "18a26dfe-0d5f-49b2-a06a-b8a1d5139dce";
  static final String UMAIRA = "15ff858b-7403-46ed-a880-849fc04d3e2f";

  static JsonNode fixture(String name) throws IOException {
    try (var in =
        CricketdataScorecardMapperTest.class.getResourceAsStream("/adapters/cricketdata/" + name)) {
      assertThat(in).as(name).isNotNull();
      return JSON.readTree(in);
    }
  }

  private static StatLineDto line(StatSheetDto sheet, String playerId) {
    return sheet.lines().stream()
        .filter(l -> l.playerId().equals(playerId))
        .findFirst()
        .orElseThrow(() -> new AssertionError("no line for " + playerId));
  }

  private static BigDecimal bd(String v) {
    return new BigDecimal(v);
  }

  @Test
  void aCompletedScorecardGivesOneLinePerPlayerKeyedByTheProviderId() throws IOException {
    StatSheetDto sheet = CricketdataScorecardMapper.map(MATCH, fixture("scorecard-completed.json"));

    assertThat(sheet.externalMatchId()).isEqualTo(MATCH);
    assertThat(sheet.completed()).isTrue();
    assertThat(sheet.completedAt()).isNull();
    assertThat(sheet.lines()).extracting(StatLineDto::playerId).doesNotHaveDuplicates();
    assertThat(sheet.lines()).hasSizeGreaterThan(15);
  }

  @Test
  void aBatterGetsBattingStatsAndAPlayingXiFlag() throws IOException {
    var sheet = CricketdataScorecardMapper.map(MATCH, fixture("scorecard-completed.json"));

    var stats = line(sheet, AINNA).stats();
    assertThat(stats)
        .containsEntry("runs", bd("10"))
        .containsEntry("balls-faced", bd("13"))
        .containsEntry("fours", bd("2"))
        .containsEntry("sixes", bd("0"))
        .containsEntry("strike-rate", bd("76.92"))
        .containsEntry("duck", bd("0"))
        .containsEntry("in-playing-xi", bd("1"));
  }

  @Test
  void aBatterDismissedForNothingHasADuckAndANotOutZeroDoesNot() throws IOException {
    var sheet = CricketdataScorecardMapper.map(MATCH, fixture("scorecard-completed.json"));

    assertThat(line(sheet, NUR_ALIYA).stats())
        .containsEntry("runs", bd("0"))
        .containsEntry("duck", bd("1"));
  }

  @Test
  void aBowlerGetsBallsFromOversAndWicketsByDismissalType() throws IOException {
    var sheet = CricketdataScorecardMapper.map(MATCH, fixture("scorecard-completed.json"));

    var suwandewi = line(sheet, SUWANDEWI);
    assertThat(suwandewi.stats())
        .containsEntry("balls-bowled", bd("18"))
        .containsEntry("runs-conceded", bd("19"))
        .containsEntry("wickets", bd("1"))
        .containsEntry("maidens", bd("0"))
        .containsEntry("economy", bd("6.3"));
    assertThat(suwandewi.events()).containsEntry("wickets", java.util.Map.of("bowled", 1));
    assertThat(line(sheet, DARA).events())
        .containsEntry("wickets", java.util.Map.of("caught", 1, "bowled", 1));
  }

  @Test
  void aPartialOverIsCountedInBalls() throws IOException {
    var sheet = CricketdataScorecardMapper.map(MATCH, fixture("scorecard-completed.json"));

    assertThat(line(sheet, ELEESA).stats()).containsEntry("balls-bowled", bd("22"));
  }

  @Test
  void aFielderGetsCatchesAndAPlayerWhoDidNotBatHasNoBattingStat() throws IOException {
    var sheet = CricketdataScorecardMapper.map(MATCH, fixture("scorecard-completed.json"));

    assertThat(line(sheet, RAHMAWATI).stats()).containsEntry("catches", bd("1"));
    var umaira = line(sheet, UMAIRA).stats();
    assertThat(umaira).containsEntry("catches", bd("1"));
    assertThat(umaira).doesNotContainKeys("runs", "balls-faced", "duck", "strike-rate");
  }

  @Test
  void aPlayerWhoBatsOrBowlsIsInThePlayingXiEvenWhenAlsoInTheCatchingArray() throws IOException {
    var sheet = CricketdataScorecardMapper.map(MATCH, fixture("scorecard-completed.json"));

    assertThat(line(sheet, UMAIRA).stats()).containsEntry("in-playing-xi", bd("1"));
    assertThat(line(sheet, AINNA).stats()).containsEntry("in-playing-xi", bd("1"));
    assertThat(line(sheet, ELEESA).stats()).containsEntry("in-playing-xi", bd("1"));
  }

  @Test
  void aSubstituteFielderInTheCatchingArrayIsNotMarkedInThePlayingXi() throws IOException {
    JsonNode body = fixture("scorecard-completed.json").deepCopy();
    var catching =
        (com.fasterxml.jackson.databind.node.ArrayNode) body.at("/data/scorecard/0/catching");
    catching.add(
        JSON.readTree(
            "{\"catcher\":{\"id\":\"sub-1\",\"name\":\"Sub (Fielder)\"},\"catch\":1,\"cb\":0,"
                + "\"stumped\":0,\"runout\":0,\"lbw\":0,\"bowled\":0}"));

    var sheet = CricketdataScorecardMapper.map(MATCH, body);

    assertThat(line(sheet, "sub-1").stats())
        .containsEntry("catches", bd("1"))
        .doesNotContainKey("in-playing-xi");
  }

  @Test
  void aStatTheProviderNeverSuppliesIsAbsentNotZero() throws IOException {
    var sheet = CricketdataScorecardMapper.map(MATCH, fixture("scorecard-completed.json"));

    assertThat(sheet.lines())
        .noneMatch(l -> l.stats().containsKey("player-of-match"))
        .noneMatch(l -> l.stats().containsKey("hit-wickets"));
  }

  @Test
  void aValueMissingFromOneRowIsLeftOutOfThatLine() throws IOException {
    JsonNode body = fixture("scorecard-completed.json").deepCopy();
    var firstBat =
        (com.fasterxml.jackson.databind.node.ObjectNode) body.at("/data/scorecard/0/batting/0");
    firstBat.remove("sr");
    firstBat.remove("6s");

    var sheet = CricketdataScorecardMapper.map(MATCH, body);

    assertThat(line(sheet, AINNA).stats())
        .doesNotContainKeys("strike-rate", "sixes")
        .containsKey("runs");
  }

  @Test
  void aMatchThatHasNotEndedIsNotCompletedAndHasNoLines() throws IOException {
    JsonNode body = fixture("scorecard-completed.json").deepCopy();
    ((com.fasterxml.jackson.databind.node.ObjectNode) body.get("data")).put("matchEnded", false);

    var sheet = CricketdataScorecardMapper.map(MATCH, body);

    assertThat(sheet.completed()).isFalse();
    assertThat(sheet.lines()).isEmpty();
  }

  @Test
  void aScorecardNotFoundAnswerIsNotCompleted() throws IOException {
    var sheet = CricketdataScorecardMapper.map(MATCH, fixture("scorecard-not-completed.json"));

    assertThat(sheet.completed()).isFalse();
    assertThat(sheet.lines()).isEmpty();
    assertThat(sheet.externalMatchId()).isEqualTo(MATCH);
  }

  @Test
  void aDailyQuotaAnswerIsItsOwnNonRetryableOutcome() throws IOException {
    assertThatThrownBy(() -> CricketdataScorecardMapper.map(MATCH, fixture("rate-limited.json")))
        .isInstanceOfSatisfying(
            AdapterCallException.class,
            e -> {
              assertThat(e.quotaExhausted()).isTrue();
              assertThat(e.retryable()).isFalse();
            });
    assertThatThrownBy(
            () ->
                CricketdataScorecardMapper.fixtures(
                    fixture("rate-limited.json"),
                    Instant.parse("2027-01-01T00:00:00Z"),
                    Instant.parse("2027-02-01T00:00:00Z")))
        .isInstanceOfSatisfying(
            AdapterCallException.class, e -> assertThat(e.quotaExhausted()).isTrue());
  }

  @Test
  void aTooManyRequestsAnswerStaysRetryable() throws IOException {
    JsonNode body = JSON.readTree("{\"status\":\"failure\",\"reason\":\"Too many requests\"}");

    assertThatThrownBy(() -> CricketdataScorecardMapper.map(MATCH, body))
        .isInstanceOfSatisfying(
            AdapterCallException.class,
            e -> {
              assertThat(e.retryable()).isTrue();
              assertThat(e.quotaExhausted()).isFalse();
            });
  }

  @Test
  void anOtherFailureAnswerIsNotRetryableAndCarriesNoProviderText() throws IOException {
    JsonNode body =
        JSON.readTree("{\"status\":\"failure\",\"reason\":\"ERR: Invalid API key abc\"}");

    assertThatThrownBy(() -> CricketdataScorecardMapper.map(MATCH, body))
        .isInstanceOfSatisfying(
            AdapterCallException.class,
            e -> {
              assertThat(e.retryable()).isFalse();
              assertThat(e.getMessage()).doesNotContain("abc");
            });
  }

  @Test
  void aBodyOfTheWrongShapeIsNotRetryable() throws IOException {
    for (String json :
        List.of(
            "{\"status\":\"success\"}",
            "{\"status\":\"success\",\"data\":{\"matchEnded\":true,\"scorecard\":\"x\"}}",
            "[]")) {
      JsonNode body = JSON.readTree(json);
      assertThatThrownBy(() -> CricketdataScorecardMapper.map(MATCH, body))
          .isInstanceOfSatisfying(
              AdapterCallException.class, e -> assertThat(e.retryable()).isFalse());
    }
  }

  @Test
  void theFixtureListGivesMatchesInTheWindowWithUtcStartAndTeams() throws IOException {
    JsonNode body = fixture("fixtures.json");
    var all =
        CricketdataScorecardMapper.fixtures(
            body, Instant.parse("2000-01-01T00:00:00Z"), Instant.parse("2100-01-01T00:00:00Z"));
    assertThat(all).hasSize(25);

    List<FixtureDto> window =
        CricketdataScorecardMapper.fixtures(
            body, Instant.parse("2026-11-27T15:00:00Z"), Instant.parse("2026-11-27T16:00:00Z"));

    assertThat(window)
        .singleElement()
        .satisfies(
            f -> {
              assertThat(f.externalMatchId()).isEqualTo("597a0b0e-59c7-4829-9e89-6eec4f167084");
              assertThat(f.startsAt()).isEqualTo(Instant.parse("2026-11-27T15:30:00Z"));
              assertThat(f.participants())
                  .containsExactly("Andaman Admirals", "Chandigarh Royal Strikers");
              assertThat(f.status()).isEqualTo("scheduled");
            });
    assertThat(all).extracting(FixtureDto::status).contains("completed");
  }
}
