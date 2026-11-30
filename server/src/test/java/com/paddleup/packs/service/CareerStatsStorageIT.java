package com.paddleup.packs.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.paddleup.packs.dto.CareerRecordDto;
import com.paddleup.packs.dto.SeasonPlayerDto;
import com.paddleup.packs.repository.SeasonDatasetRepository;
import com.paddleup.support.AbstractPostgresIT;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** AC-2: career stats are kept with the dataset's players and the append-only rule still holds. */
class CareerStatsStorageIT extends AbstractPostgresIT {

  @Autowired SeasonDatasetRepository repository;
  @Autowired SeasonDatasetService service;
  @Autowired JdbcTemplate jdbc;

  private static final Map<String, CareerRecordDto> CAREER =
      Map.of(
          "f1",
          new CareerRecordDto(
              41, Map.of("g1", Map.of("a", "86", "b", "9.6"), "g2", Map.of("a", "52"))));

  private SeasonPlayerDto player(int position, Map<String, CareerRecordDto> career) {
    return new SeasonPlayerDto(
        UUID.randomUUID(),
        position,
        "P" + position,
        "Chile",
        "r1",
        List.of("t"),
        20,
        "S",
        null,
        career);
  }

  private UUID store(String pack, List<SeasonPlayerDto> players) {
    UUID user = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO users (id, email, display_name, avatar, created_at, updated_at)"
            + " VALUES (?, ?, 'Ann', 'preset-01', now(), now())",
        user,
        "cs-" + user + "@example.test");
    UUID id = UUID.randomUUID();
    repository.insert(id, pack, 1, "1.0.0", "csv", user, Instant.now(), 0, List.of("S"), players);
    return id;
  }

  @Test
  void careerStatsRoundTripWithThePlayersAndAPlayerWithoutNoneReadsEmpty() {
    String pack = "cs-" + UUID.randomUUID();
    var withStats = player(0, CAREER);
    var without = player(1, Map.of());
    store(pack, List.of(withStats, without));

    var stored = service.latest(pack).orElseThrow().players();

    assertThat(stored.get(0).career()).isEqualTo(CAREER);
    assertThat(stored.get(0).career().get("f1").played()).isEqualTo(41);
    assertThat(stored.get(1).career()).isEmpty();
    assertThat(
            jdbc.queryForObject(
                "SELECT career_stats IS NULL FROM season_players WHERE id = ?",
                Boolean.class,
                without.id()))
        .isTrue();
  }

  @Test
  void careerStatsByPlayerIdListsOnlyPlayersThatHaveSome() {
    String pack = "cs-" + UUID.randomUUID();
    var withStats = player(0, CAREER);
    var without = player(1, Map.of());
    store(pack, List.of(withStats, without));

    var found = service.careerStats(List.of(withStats.id(), without.id(), UUID.randomUUID()));

    assertThat(found).containsOnlyKeys(withStats.id());
    assertThat(found.get(withStats.id())).isEqualTo(CAREER);
    assertThat(service.careerStats(List.of())).isEmpty();
  }

  @Test
  void aPlayersCareerStatsCannotBeChangedOrRemoved() {
    var withStats = player(0, CAREER);
    store("cs-" + UUID.randomUUID(), List.of(withStats));

    assertThatThrownBy(
            () ->
                jdbc.update(
                    "UPDATE season_players SET career_stats = NULL WHERE id = ?", withStats.id()))
        .hasMessageContaining("append-only");
    assertThatThrownBy(() -> jdbc.update("DELETE FROM season_players WHERE id = ?", withStats.id()))
        .hasMessageContaining("append-only");
  }

  @Test
  void careerStatsMustBeAJsonObject() {
    var p = player(0, Map.of());
    store("cs-" + UUID.randomUUID(), List.of(p));
    UUID dataset =
        jdbc.queryForObject(
            "SELECT dataset_id FROM season_players WHERE id = ?", UUID.class, p.id());

    assertThatThrownBy(
            () ->
                jdbc.update(
                    "INSERT INTO season_players (id, dataset_id, position, name, country, role_key,"
                        + " tag_keys, base_price, set_name, career_stats) VALUES (?, ?, 5, 'X', 'Y',"
                        + " 'r', ARRAY['t'], 20, 'S', '[1]'::jsonb)",
                    UUID.randomUUID(),
                    dataset))
        .hasMessageContaining("career_stats");
  }
}
