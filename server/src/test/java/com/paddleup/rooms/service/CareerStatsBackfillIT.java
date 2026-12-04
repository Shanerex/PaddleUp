package com.paddleup.rooms.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.paddleup.rooms.AbstractRoomsIT;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** Rooms made before the career-stats snapshot get their pack's block while not yet live. */
class CareerStatsBackfillIT extends AbstractRoomsIT {

  @Autowired CareerStatsBackfill backfill;

  UUID roomId;

  @BeforeEach
  void room() {
    importSeason("cricket-t20", SEASON_CSV);
    roomId = UUID.fromString(createRoom(person()));
  }

  private String heading() {
    return jdbc.queryForObject(
        "SELECT pack_snapshot -> 'careerStats' ->> 'heading' FROM rooms WHERE id = ?",
        String.class,
        roomId);
  }

  @Test
  void aRoomNotYetLiveWithoutTheBlockGetsItOnce() {
    jdbc.update(
        "UPDATE rooms SET pack_snapshot = pack_snapshot - 'careerStats' WHERE id = ?", roomId);

    assertThat(backfill.backfillMissing()).isEqualTo(1);
    assertThat(heading()).isEqualTo("{format} career");
    assertThat(backfill.backfillMissing()).isZero();
  }

  @Test
  void aSnapshotMissingAPartTheCardNeedsIsReplaced() {
    jdbc.update(
        "UPDATE rooms SET pack_snapshot = pack_snapshot #- '{careerStats,played}' WHERE id = ?",
        roomId);

    assertThat(backfill.backfillMissing()).isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "SELECT pack_snapshot -> 'careerStats' -> 'played' ->> 'id' FROM rooms WHERE id = ?",
                String.class,
                roomId))
        .isEqualTo("matches");
  }

  @Test
  void aLiveRoomIsLeftAlone() {
    jdbc.update(
        "UPDATE rooms SET pack_snapshot = pack_snapshot - 'careerStats', state = 'auction_live'"
            + " WHERE id = ?",
        roomId);

    assertThat(backfill.backfillMissing()).isZero();
    assertThat(heading()).isNull();
  }
}
