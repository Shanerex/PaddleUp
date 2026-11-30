package com.paddleup.scoring.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.paddleup.packs.dto.StatLineDto;
import com.paddleup.packs.dto.StatSheetDto;
import com.paddleup.rooms.AbstractRoomsIT;
import com.paddleup.rooms.service.ScoringRoomPort;
import com.paddleup.support.StubFootballAdapter;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.TestPropertySource;

/**
 * Ingestion tests on the stub football pack with a scripted adapter, run on the calling thread and
 * with a recording sleeper. Every test gets its own UTC day on the frozen clock, so the daily
 * budgets of one test never count another's runs in the shared database.
 */
@TestPropertySource(
    properties = {
      "paddleup.packs.dir=src/test/resources/packs-adapter/with-key",
      "paddleup.admin.emails=ingest-admin@example.test",
      "paddleup.ingestion.enabled=true",
      "paddleup.ingestion.nightly-cron=-",
      "paddleup.ingestion.sync=true"
    })
@Import(AbstractIngestionIT.Stubs.class)
abstract class AbstractIngestionIT extends AbstractRoomsIT {

  static final String PACK = "stub-football";
  static final String ADMIN_EMAIL = "ingest-admin@example.test";
  private static final AtomicInteger DAYS = new AtomicInteger();

  static final String CSV =
      """
      name,country,role,tags,base_price,set,provider_id
      Ana Gil,Spain,gk,local,500000,Keepers,pv-1
      Bo Dan,Brazil,def,foreign,1000000,Defence,pv-2
      Di Fox,Chile,fwd,foreign,300000,Attack,pv-3
      Ed Hu,Spain,mid,local,300000,Attack,pv-4
      """;

  /** Records the waits instead of making them. */
  static class RecordingSleeper implements Sleeper {
    final List<Duration> waits = new CopyOnWriteArrayList<>();

    @Override
    public void sleep(Duration duration) {
      waits.add(duration);
    }
  }

  @TestConfiguration
  static class Stubs {
    @Bean
    StubFootballAdapter stubFootballAdapter() {
      return new StubFootballAdapter();
    }

    @Bean
    @Primary
    RecordingSleeper recordingSleeper() {
      return new RecordingSleeper();
    }
  }

  @Autowired protected StubFootballAdapter adapter;
  @Autowired protected RecordingSleeper sleeper;
  @Autowired protected MatchStatsService matchStats;
  @Autowired protected ScoringRoomPort port;
  @Autowired protected ScoringService scoring;

  /** Midday of this test's own UTC day. */
  protected Instant day;

  @BeforeEach
  void ingestionDay() {
    adapter.reset();
    sleeper.waits.clear();
    day = Instant.parse("2031-01-01T12:00:00Z").plus(Duration.ofDays(DAYS.getAndIncrement()));
    clock.freeze(day);
  }

  /** Imports the four-player stub dataset as a new version and returns its id. */
  protected UUID newDataset() {
    importSeason(PACK, CSV);
    return seasons.latest(PACK).orElseThrow().id();
  }

  protected UUID roomOn(Person commissioner) {
    return UUID.fromString(createRoom(commissioner, PACK, "standard"));
  }

  /** A match that started a day ago, so a nightly run looks at it. */
  protected void match(UUID dataset, String matchId) {
    matchStats.upsertMatch(dataset, matchId, day.minus(Duration.ofDays(1)));
  }

  protected static StatLineDto line(String provider, String assists, String saves) {
    return new StatLineDto(
        provider,
        Map.of("assists", new BigDecimal(assists), "saves", new BigDecimal(saves)),
        Map.of());
  }

  protected static StatSheetDto sheet(String matchId, StatLineDto... lines) {
    return new StatSheetDto(matchId, List.of(lines), true, Instant.parse("2031-01-01T08:00:00Z"));
  }

  /** The dataset player with this provider id. */
  protected UUID seasonPlayer(UUID dataset, String providerId) {
    UUID id = seasons.providerIndex(dataset).get(providerId);
    assertThat(id).as("provider id " + providerId).isNotNull();
    return id;
  }

  protected int count(String sql, Object... args) {
    return jdbc.queryForObject(sql, Integer.class, args);
  }

  protected List<String> pointRows(UUID roomId, String matchId) {
    return new ArrayList<>(
        jdbc.queryForList(
            "SELECT pool_player_id || ':' || total FROM scoring_points WHERE room_id = ?"
                + " AND match_id = ? ORDER BY 1",
            String.class,
            roomId,
            matchId));
  }
}
