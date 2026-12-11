package com.paddleup.rooms;

import static org.assertj.core.api.Assertions.assertThat;

import com.paddleup.support.AbstractPostgresIT;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;

/** V17 maps each stored room config to one lot timer in 5-30 and drops the two old keys. */
class LotTimerMigrationIT extends AbstractPostgresIT {

  @Autowired JdbcTemplate jdbc;

  private UUID user() {
    UUID id = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO users (id, email, display_name, avatar, created_at, updated_at)"
            + " VALUES (?, ?, 'Ann', 'preset-01', now(), now())",
        id,
        "lot-timer-" + id + "@example.test");
    return id;
  }

  private UUID room(UUID commissioner, String config) {
    UUID id = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO rooms (id, state, commissioner_user_id, pack_id, pack_version, preset_id,"
            + " pack_snapshot, config, created_at, updated_at)"
            + " VALUES (?, 'setup', ?, 'p', '1', 'x', '{}'::jsonb, ?::jsonb, now(), now())",
        id,
        commissioner,
        config);
    return id;
  }

  private void migrate() throws Exception {
    String sql =
        new ClassPathResource("db/migration/V17__lot_timer.sql")
            .getContentAsString(StandardCharsets.UTF_8);
    jdbc.execute(sql);
  }

  private Integer lotSeconds(UUID room) {
    return jdbc.queryForObject(
        "SELECT (config ->> 'lotSeconds')::int FROM rooms WHERE id = ?", Integer.class, room);
  }

  private int version(UUID room) {
    return jdbc.queryForObject(
        "SELECT config_version FROM rooms WHERE id = ?", Integer.class, room);
  }

  @Test
  void mapsBidSecondsClampedAndDropsTheOldKeys() throws Exception {
    UUID commissioner = user();
    UUID normal = room(commissioner, "{\"openSeconds\":30,\"bidSeconds\":15,\"gapSeconds\":7}");
    UUID tooHigh = room(commissioner, "{\"openSeconds\":3,\"bidSeconds\":60}");
    UUID tooLow = room(commissioner, "{\"openSeconds\":200,\"bidSeconds\":1}");
    UUID none = room(commissioner, "{\"gapSeconds\":5}");

    migrate();

    assertThat(lotSeconds(normal)).isEqualTo(15);
    assertThat(lotSeconds(tooHigh)).isEqualTo(30);
    assertThat(lotSeconds(tooLow)).isEqualTo(5);
    assertThat(lotSeconds(none)).isEqualTo(10);
    for (UUID id : new UUID[] {normal, tooHigh, tooLow, none}) {
      assertThat(
              jdbc.queryForObject(
                  "SELECT jsonb_exists(config, 'openSeconds') OR jsonb_exists(config, 'bidSeconds') FROM rooms WHERE id = ?",
                  Boolean.class,
                  id))
          .isFalse();
      assertThat(version(id)).isEqualTo(2);
    }
    assertThat(
            jdbc.queryForObject(
                "SELECT (config ->> 'gapSeconds')::int FROM rooms WHERE id = ?",
                Integer.class,
                normal))
        .isEqualTo(7);
  }

  @Test
  void aRoomAlreadyOnLotSecondsIsLeftAlone() throws Exception {
    UUID id = room(user(), "{\"lotSeconds\":22}");

    migrate();

    assertThat(lotSeconds(id)).isEqualTo(22);
    assertThat(version(id)).isEqualTo(1);
  }
}
