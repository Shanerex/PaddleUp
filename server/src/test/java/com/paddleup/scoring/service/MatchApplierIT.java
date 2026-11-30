package com.paddleup.scoring.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.paddleup.packs.dto.StatLineDto;
import com.paddleup.scoring.model.IngestRunMatch.Result;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** AC-10, AC-11, AC-12, AC-13: one fetched match applied to a dataset, in one transaction. */
class MatchApplierIT extends AbstractIngestionIT {

  @Autowired MatchApplier applier;
  @Autowired com.paddleup.scoring.repository.IngestAlertRepository alertRepo;

  UUID dataset;
  UUID room;

  @BeforeEach
  void setUp() {
    dataset = newDataset();
    room = roomOn(person());
    match(dataset, "m1");
  }

  private UUID aRun() {
    return aRun(dataset);
  }

  private UUID aRun(UUID dataset) {
    UUID run = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO ingest_runs (id, dataset_id, trigger_kind, started_at, outcome)"
            + " VALUES (?, ?, 'nightly', now(), 'interrupted')",
        run,
        dataset);
    return run;
  }

  @Test
  void aMappedLineIsStoredScoredAndTheRoomRecomputed() {
    var result = applier.apply(dataset, "m1", sheet("m1", line("pv-1", "2", "6")), aRun());

    assertThat(result.result()).isEqualTo(Result.APPLIED);
    assertThat(result.held()).isZero();
    assertThat(count("SELECT count(*) FROM scoring_stat_values WHERE dataset_id = ?", dataset))
        .isEqualTo(2);
    assertThat(pointRows(room, "m1")).hasSize(1);
    assertThat(
            count(
                "SELECT count(*) FROM ingest_match_state WHERE dataset_id = ? AND status = 'applied'",
                dataset))
        .isEqualTo(1);
  }

  @Test
  void anUnchangedDiffWritesNothing() {
    applier.apply(dataset, "m1", sheet("m1", line("pv-1", "2", "6")), aRun());
    String computedBefore =
        jdbc.queryForObject(
            "SELECT computed_at::text FROM scoring_points WHERE room_id = ?", String.class, room);
    String rulesVersion =
        jdbc.queryForObject(
            "SELECT version::text FROM scoring_rule_sets WHERE room_id = ?", String.class, room);
    clock.advance(java.time.Duration.ofHours(1));

    var again = applier.apply(dataset, "m1", sheet("m1", line("pv-1", "2.0", "6")), aRun());

    assertThat(again.result()).isEqualTo(Result.UNCHANGED);
    assertThat(
            jdbc.queryForObject(
                "SELECT computed_at::text FROM scoring_points WHERE room_id = ?",
                String.class,
                room))
        .isEqualTo(computedBefore);
    assertThat(
            jdbc.queryForObject(
                "SELECT version::text FROM scoring_rule_sets WHERE room_id = ?",
                String.class,
                room))
        .isEqualTo(rulesVersion);
  }

  @Test
  void aChangedValueIsWrittenAndRescored() {
    applier.apply(dataset, "m1", sheet("m1", line("pv-1", "2", "6")), aRun());
    var before = pointRows(room, "m1");

    var again = applier.apply(dataset, "m1", sheet("m1", line("pv-1", "3", "6")), aRun());

    assertThat(again.result()).isEqualTo(Result.APPLIED);
    assertThat(pointRows(room, "m1")).isNotEqualTo(before).hasSize(1);
  }

  @Test
  void anUnmappedPlayerIsHeldRawUnscoredWithOneAlertHoweverManyRuns() {
    for (int i = 0; i < 4; i++) {
      var r =
          applier.apply(
              dataset, "m1", sheet("m1", line("pv-1", "1", "0"), line("zz-9", "5", "0")), aRun());
      assertThat(r.held()).isEqualTo(1);
    }

    assertThat(
            count(
                "SELECT count(*) FROM ingest_alerts WHERE dataset_id = ? AND kind = 'unmapped'",
                dataset))
        .isEqualTo(1);
    assertThat(
            count(
                "SELECT count(*) FROM ingest_held_rows WHERE dataset_id = ? AND provider_player_id = 'zz-9'",
                dataset))
        .isEqualTo(1);
    assertThat(pointRows(room, "m1")).hasSize(1);
  }

  @Test
  void anAdminMapBeatsTheDatasetProviderId() {
    UUID other = seasonPlayer(dataset, "pv-2");
    UUID admin = jdbc.queryForObject("SELECT id FROM users LIMIT 1", UUID.class);
    jdbc.update(
        "INSERT INTO ingest_player_maps (dataset_id, provider_player_id, season_player_id, mapped_by,"
            + " mapped_at) VALUES (?, 'pv-1', ?, ?, now())",
        dataset,
        other,
        admin);

    applier.apply(dataset, "m1", sheet("m1", line("pv-1", "2", "6")), aRun());

    assertThat(
            jdbc.queryForList(
                "SELECT DISTINCT season_player_id FROM scoring_stat_values WHERE dataset_id = ?",
                UUID.class,
                dataset))
        .containsExactly(other);
  }

  @Test
  void aBadLineIsQuarantinedWithItsFieldAndTheOthersApply() {
    var negative = new StatLineDto("pv-2", Map.of("assists", new BigDecimal("-1")), Map.of());
    var unknown = new StatLineDto("pv-3", Map.of("tackles", BigDecimal.ONE), Map.of());
    var badEvent = new StatLineDto("pv-4", Map.of(), Map.of("goals", Map.of("header", 1)));

    var result =
        applier.apply(
            dataset,
            "m1",
            sheet("m1", line("pv-1", "2", "0"), negative, unknown, badEvent),
            aRun());

    assertThat(result.result()).isEqualTo(Result.APPLIED);
    assertThat(result.held()).isEqualTo(3);
    assertThat(
            jdbc.queryForList(
                "SELECT provider_player_id || ':' || reason || ':' || field FROM ingest_held_rows"
                    + " WHERE dataset_id = ? ORDER BY 1",
                String.class,
                dataset))
        .containsExactly(
            "pv-2:below_min:assists",
            "pv-3:unknown_stat:tackles",
            "pv-4:unknown_event_type:goals/header");
    assertThat(
            count(
                "SELECT count(*) FROM ingest_alerts WHERE dataset_id = ? AND kind = 'invalid_row'",
                dataset))
        .isEqualTo(3);
    assertThat(
            jdbc.queryForList(
                "SELECT DISTINCT season_player_id FROM scoring_stat_values WHERE dataset_id = ?",
                UUID.class,
                dataset))
        .containsExactly(seasonPlayer(dataset, "pv-1"));
  }

  @Test
  void aHeldRowThatTheProviderFixesIsReleased() {
    applier.apply(
        dataset,
        "m1",
        sheet("m1", new StatLineDto("pv-2", Map.of("assists", new BigDecimal("-1")), Map.of())),
        aRun());
    assertThat(count("SELECT count(*) FROM ingest_held_rows WHERE dataset_id = ?", dataset))
        .isEqualTo(1);

    var fixed = applier.apply(dataset, "m1", sheet("m1", line("pv-2", "1", "0")), aRun());

    assertThat(fixed.held()).isZero();
    assertThat(count("SELECT count(*) FROM ingest_held_rows WHERE dataset_id = ?", dataset))
        .isZero();
    assertThat(List.of(fixed.result())).containsExactly(Result.APPLIED);
  }

  private List<String> storedValues() {
    return jdbc.queryForList(
        "SELECT season_player_id || ':' || stat || ':' || value FROM scoring_stat_values"
            + " WHERE dataset_id = ? AND match_id = 'm1' ORDER BY 1",
        String.class,
        dataset);
  }

  /**
   * CR-5: mapping a held player to a dataset player the match already scores must not overwrite.
   */
  @Test
  void mappingToAPlayerAlreadyScoredInTheMatchHoldsTheRowAsADuplicateAndKeepsTheLine() {
    applier.apply(
        dataset, "m1", sheet("m1", line("pv-1", "2", "6"), line("zz-9", "5", "1")), aRun());
    var before = storedValues();
    assertThat(before).isNotEmpty();

    int changed = applier.applyMapped(dataset, "zz-9", seasonPlayer(dataset, "pv-1"));

    assertThat(changed).isZero();
    assertThat(storedValues()).isEqualTo(before);
    assertThat(
            jdbc.queryForList(
                "SELECT reason FROM ingest_held_rows WHERE dataset_id = ? AND provider_player_id ="
                    + " 'zz-9'",
                String.class,
                dataset))
        .containsExactly(MatchApplier.DUPLICATE_PLAYER);
  }

  /** CR-7: a refetch that lacks a player, or holds their line back, keeps what was applied. */
  @Test
  void aWeakerRefetchKeepsTheStoredValuesOfAPlayerMissingFromTheSheet() {
    applier.apply(
        dataset, "m1", sheet("m1", line("pv-1", "2", "6"), line("pv-2", "1", "3")), aRun());
    var before = storedValues();

    var again = applier.apply(dataset, "m1", sheet("m1", line("pv-1", "2", "6")), aRun());

    assertThat(again.result()).isEqualTo(Result.UNCHANGED);
    assertThat(storedValues()).isEqualTo(before);
  }

  @Test
  void aWeakerRefetchKeepsTheStoredValuesOfAPlayerWhoseNewLineIsHeld() {
    applier.apply(
        dataset, "m1", sheet("m1", line("pv-1", "2", "6"), line("pv-2", "1", "3")), aRun());
    var before = storedValues();
    var bad = new StatLineDto("pv-2", Map.of("assists", new BigDecimal("-1")), Map.of());

    var again = applier.apply(dataset, "m1", sheet("m1", line("pv-1", "2", "6"), bad), aRun());

    assertThat(again.held()).isEqualTo(1);
    assertThat(storedValues()).isEqualTo(before);
  }

  @Test
  void aPlayerPresentInTheNewSheetIsStillReplacedWhileTheOthersStay() {
    applier.apply(
        dataset, "m1", sheet("m1", line("pv-1", "2", "6"), line("pv-2", "1", "3")), aRun());

    var again = applier.apply(dataset, "m1", sheet("m1", line("pv-1", "4", "6")), aRun());

    assertThat(again.result()).isEqualTo(Result.APPLIED);
    assertThat(storedValues())
        .anyMatch(v -> v.startsWith(seasonPlayer(dataset, "pv-1") + ":assists:4"))
        .anyMatch(v -> v.startsWith(seasonPlayer(dataset, "pv-2") + ":assists:1"));
  }

  /** CR-13: a refetch that lacks a player must not drop that player's held row. */
  @Test
  void aHeldRowOfAPlayerMissingFromARefetchStaysHeldAndScoresWhenMappedLater() {
    applier.apply(
        dataset, "m1", sheet("m1", line("pv-1", "1", "0"), line("zz-9", "5", "0")), aRun());
    assertThat(count("SELECT count(*) FROM ingest_held_rows WHERE dataset_id = ?", dataset))
        .isEqualTo(1);

    applier.apply(dataset, "m1", sheet("m1", line("pv-1", "1", "0")), aRun());

    assertThat(
            count(
                "SELECT count(*) FROM ingest_held_rows WHERE dataset_id = ? AND"
                    + " provider_player_id = 'zz-9'",
                dataset))
        .isEqualTo(1);
  }

  /** CR-14: one provider id on two players is credited to neither, and held as unmapped. */
  @Test
  void aProviderIdSharedByTwoPlayersIsNotCreditedToEitherAndIsHeld() {
    importSeason(
        PACK,
        """
        name,country,role,tags,base_price,set,provider_id
        Ana Gil,Spain,gk,local,500000,Keepers,dup-1
        Bo Dan,Brazil,def,foreign,1000000,Defence,dup-1
        Di Fox,Chile,fwd,foreign,300000,Attack,pv-3
        """);
    UUID dup = seasons.latest(PACK).orElseThrow().id();
    match(dup, "m1");

    assertThat(seasons.providerIndex(dup)).containsOnlyKeys("pv-3");
    var result =
        applier.apply(
            dup, "m1", sheet("m1", line("dup-1", "2", "6"), line("pv-3", "1", "0")), aRun(dup));

    assertThat(result.held()).isEqualTo(1);
    assertThat(
            count(
                "SELECT count(*) FROM ingest_held_rows WHERE dataset_id = ? AND"
                    + " provider_player_id = 'dup-1'",
                dup))
        .isEqualTo(1);
    assertThat(
            count(
                "SELECT count(DISTINCT season_player_id) FROM scoring_stat_values"
                    + " WHERE dataset_id = ?",
                dup))
        .isEqualTo(1);
  }

  private String alertStatusOf(String provider) {
    return jdbc.queryForObject(
        "SELECT string_agg(status, ',') FROM ingest_alerts WHERE dataset_id = ? AND"
            + " provider_player_id = ?",
        String.class,
        dataset,
        provider);
  }

  /** CR-25: an alert whose held row the provider has fixed is no longer open. */
  @Test
  void aProviderCorrectedRowResolvesItsInvalidRowAlert() {
    var bad = new StatLineDto("pv-2", Map.of("assists", new BigDecimal("-1")), Map.of());
    applier.apply(dataset, "m1", sheet("m1", bad), aRun());
    assertThat(alertStatusOf("pv-2")).isEqualTo("open");

    applier.apply(dataset, "m1", sheet("m1", line("pv-2", "1", "0")), aRun());

    assertThat(alertStatusOf("pv-2")).isEqualTo("dismissed");
    assertThat(
            count(
                "SELECT count(*) FROM ingest_alerts WHERE dataset_id = ? AND status = 'open'",
                dataset))
        .isZero();

    // The row going bad again opens the same alert again, so an admin sees it.
    applier.apply(dataset, "m1", sheet("m1", bad), aRun());
    assertThat(alertStatusOf("pv-2")).isEqualTo("open");
  }

  @Test
  void anUnmappedAlertWithNoHeldRowLeftIsResolvedWhenThePlayerIsNowScored() {
    applier.apply(dataset, "m1", sheet("m1", line("zz-9", "5", "0")), aRun());
    assertThat(alertStatusOf("zz-9")).isEqualTo("open");
    UUID admin = jdbc.queryForObject("SELECT id FROM users LIMIT 1", UUID.class);
    jdbc.update(
        "INSERT INTO ingest_player_maps (dataset_id, provider_player_id, season_player_id, mapped_by,"
            + " mapped_at) VALUES (?, 'zz-9', ?, ?, now())",
        dataset,
        seasonPlayer(dataset, "pv-3"),
        admin);

    applier.apply(dataset, "m1", sheet("m1", line("zz-9", "5", "0")), aRun());

    assertThat(count("SELECT count(*) FROM ingest_held_rows WHERE dataset_id = ?", dataset))
        .isZero();
    assertThat(alertStatusOf("zz-9")).isEqualTo("mapped");
  }

  @Test
  void anUnmappedAlertStaysOpenWhileAnotherMatchStillHoldsTheRow() {
    match(dataset, "m2");
    applier.apply(dataset, "m1", sheet("m1", line("zz-9", "5", "0")), aRun());
    applier.apply(dataset, "m2", sheet("m2", line("zz-9", "5", "0")), aRun());
    UUID admin = jdbc.queryForObject("SELECT id FROM users LIMIT 1", UUID.class);
    jdbc.update(
        "INSERT INTO ingest_player_maps (dataset_id, provider_player_id, season_player_id, mapped_by,"
            + " mapped_at) VALUES (?, 'zz-9', ?, ?, now())",
        dataset,
        seasonPlayer(dataset, "pv-3"),
        admin);

    applier.apply(dataset, "m1", sheet("m1", line("zz-9", "5", "0")), aRun());

    assertThat(alertStatusOf("zz-9")).isEqualTo("open");
  }

  // ---- CR-26, CR-18: raw size is bytes of the stored form; a truncated row is never applied ----

  private static StatLineDto hugeLine(String provider) {
    return new StatLineDto(provider, Map.of("\u20ac".repeat(5_500), BigDecimal.ONE), Map.of());
  }

  @Test
  void aHeldRowWhoseUtf8BytesExceedTheDbLimitIsHeldTruncatedInsteadOfFailingTheMatch() {
    var result =
        applier.apply(dataset, "m1", sheet("m1", line("pv-1", "1", "0"), hugeLine("zz-9")), aRun());

    assertThat(result.held()).isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "SELECT raw::text FROM ingest_held_rows WHERE dataset_id = ? AND"
                    + " provider_player_id = 'zz-9'",
                String.class,
                dataset))
        .contains("truncated");
    assertThat(pointRows(room, "m1")).hasSize(1);
  }

  @Test
  void aTruncatedHeldRowIsNeverAppliedOrDeletedByAMapAndStaysFlagged() {
    applier.apply(dataset, "m1", sheet("m1", hugeLine("zz-9")), aRun());

    int changed = applier.applyMapped(dataset, "zz-9", seasonPlayer(dataset, "pv-3"));

    assertThat(changed).isZero();
    assertThat(storedValues()).isEmpty();
    assertThat(
            jdbc.queryForList(
                "SELECT reason FROM ingest_held_rows WHERE dataset_id = ? AND provider_player_id ="
                    + " 'zz-9'",
                String.class,
                dataset))
        .containsExactly(MatchApplier.ROW_TOO_LARGE);
    assertThat(
            count(
                "SELECT count(*) FROM ingest_alerts WHERE dataset_id = ? AND kind = 'invalid_row'"
                    + " AND status = 'open'",
                dataset))
        .isEqualTo(1);
  }

  @Test
  void anOverLongProviderPlayerIdIsCappedWhenHeld() {
    var result =
        applier.apply(dataset, "m1", sheet("m1", line("q".repeat(5_000), "1", "0")), aRun());

    assertThat(result.held()).isEqualTo(1);
    assertThat(
            count(
                "SELECT count(*) FROM ingest_held_rows WHERE dataset_id = ? AND"
                    + " length(provider_player_id) <= 128",
                dataset))
        .isEqualTo(1);
  }

  /** CR-34: over-long ids sharing a 128-char prefix are held, alerted and mapped apart. */
  @Test
  void overLongIdsSharingAPrefixAreHeldUnderTheirOwnRowsAndAlerts() {
    String prefix = "p".repeat(200);

    var result =
        applier.apply(
            dataset,
            "m1",
            sheet("m1", line(prefix + "-a", "1", "0"), line(prefix + "-b", "2", "0")),
            aRun());

    assertThat(result.held()).isEqualTo(2);
    assertThat(count("SELECT count(*) FROM ingest_held_rows WHERE dataset_id = ?", dataset))
        .isEqualTo(2);
    assertThat(
            count(
                "SELECT count(*) FROM ingest_alerts WHERE dataset_id = ? AND kind = 'unmapped'",
                dataset))
        .isEqualTo(2);
  }

  /** CR-34: the alert of an over-long id clears once the admin's map scores the row. */
  @Test
  void anOverLongIdMappedByAnAdminIsScoredAndItsAlertAndHeldRowClear() {
    String id = "q".repeat(300);
    applier.apply(dataset, "m1", sheet("m1", line(id, "2", "6")), aRun());
    String stored =
        jdbc.queryForObject(
            "SELECT provider_player_id FROM ingest_alerts WHERE dataset_id = ?",
            String.class,
            dataset);
    UUID admin = jdbc.queryForObject("SELECT id FROM users LIMIT 1", UUID.class);
    alertRepo.upsertMap(dataset, stored, seasonPlayer(dataset, "pv-1"), admin, day);

    var again = applier.apply(dataset, "m1", sheet("m1", line(id, "2", "6")), aRun());

    assertThat(again.held()).isZero();
    assertThat(count("SELECT count(*) FROM ingest_held_rows WHERE dataset_id = ?", dataset))
        .isZero();
    assertThat(
            count(
                "SELECT count(*) FROM ingest_alerts WHERE dataset_id = ? AND status = 'open'",
                dataset))
        .isZero();
    assertThat(pointRows(room, "m1")).hasSize(1);
  }

  @Test
  void theHeldKeyIsTheIdItselfWhenItFitsAndAlwaysFitsTheCapOtherwise() {
    assertThat(MatchApplier.key("pv-1")).isEqualTo("pv-1");
    assertThat(MatchApplier.key("x".repeat(128))).hasSize(128);
    String a = MatchApplier.key("x".repeat(500) + "a");
    assertThat(a).hasSize(128).isEqualTo(MatchApplier.key("x".repeat(500) + "a"));
    assertThat(a).isNotEqualTo(MatchApplier.key("x".repeat(500) + "b"));
  }
}
