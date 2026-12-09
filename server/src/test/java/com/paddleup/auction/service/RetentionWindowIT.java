package com.paddleup.auction.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.paddleup.auction.RetentionSupport;
import com.paddleup.auction.model.AuctionState;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/**
 * AC-1 to AC-6, AC-18 to AC-20: Continue and Fresh schedules, the retention window, its close and
 * the go-live that applies it, over HTTP.
 */
class RetentionWindowIT extends RetentionSupport {

  @org.springframework.beans.factory.annotation.Autowired
  org.springframework.transaction.PlatformTransactionManager txManager;

  private String phase(Room room) {
    return state(room, room.commissioner()).get("phase").asText();
  }

  private boolean locked(Room room) {
    return Boolean.TRUE.equals(
        jdbc.queryForObject(
            "SELECT retention_locked FROM rooms WHERE id = ?",
            Boolean.class,
            UUID.fromString(room.id())));
  }

  private int cardsOf(JsonNode cards, UUID franchise) {
    for (JsonNode c : cards) {
      if (c.get("franchiseId").asText().equals(franchise.toString())) {
        return c.get("cards").asInt();
      }
    }
    return -1;
  }

  private org.springframework.http.ResponseEntity<String> freshSchedule(Room room, Instant start) {
    return put(
        room.commissioner(),
        auction(room, "/schedule"),
        Map.of("startsAt", start.toString(), "mode", "fresh"));
  }

  // ---- AC-19, AC-1, AC-5: the schedule submit ----

  @Test
  void aCustomCostContinueScheduleWithAnUnsetCostIsRefusedAndSchedulesNothing() {
    Room room = room(3, 12);
    clock.freeze(T0.minusSeconds(3600));
    retentionConfig(room, 2, 1, "custom");
    var unset =
        put(
            room.commissioner(),
            "/api/rooms/" + room.id() + "/previous-squads/" + room.franchise(0),
            Map.of("players", List.of(Map.of("playerId", pool(room).get(0).toString()))));
    assertThat(unset.getStatusCode()).as(unset.getBody()).isEqualTo(HttpStatus.OK);

    var refused = scheduleContinue(room, T0, T0.minusSeconds(600));
    assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(body(refused).get("error").asText()).isEqualTo("no_cost");
    assertThat(eventCount(room, "scheduled")).isZero();

    previous(room, 0, pool(room).subList(0, 1), 500);
    assertThat(scheduleContinue(room, T0, T0.minusSeconds(600)).getStatusCode())
        .isEqualTo(HttpStatus.OK);
  }

  @Test
  void aContinueScheduleWithNoPreviousSquadOrABadCloseIsRefusedAndSchedulesNothing() {
    Room room = room(3, 12);
    clock.freeze(T0.minusSeconds(3600));

    var none = scheduleContinue(room, T0, T0.minusSeconds(600));
    assertThat(none.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(body(none).get("error").asText()).isEqualTo("no_previous_squad");
    assertThat(get(room.commissioner(), auction(room, "")).getStatusCode())
        .isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(eventCount(room, "scheduled")).isZero();

    retentionConfig(room, 2, 1, "slab");
    previous(room, 0, pool(room).subList(0, 2), 0);
    for (Instant bad : List.of(T0, T0.plusSeconds(1))) {
      var refused = scheduleContinue(room, T0, bad);
      assertThat(refused.getStatusCode()).as(bad.toString()).isEqualTo(HttpStatus.BAD_REQUEST);
      assertThat(body(refused).get("message").asText()).contains("before the start");
    }
    var gone = scheduleContinue(room, T0, T0.minusSeconds(7200));
    assertThat(gone.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(body(gone).get("message").asText()).contains("in the past");
    var noClose =
        put(
            room.commissioner(),
            auction(room, "/schedule"),
            Map.of("startsAt", T0.toString(), "mode", "continue"));
    assertThat(noClose.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    var oddMode =
        put(
            room.commissioner(),
            auction(room, "/schedule"),
            Map.of("startsAt", T0.toString(), "mode", "sometimes"));
    assertThat(oddMode.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(eventCount(room, "scheduled")).isZero();
    assertThat(
            jdbc.queryForObject(
                "SELECT state FROM rooms WHERE id = ?", String.class, UUID.fromString(room.id())))
        .isEqualTo("setup");
  }

  @Test
  void aValidContinueScheduleOpensTheWindowInOneEventAndARescheduleKeepsTheModeAndTheClose() {
    Room room = continueRoom(12);
    clock.freeze(T0.minusSeconds(3600));
    Instant close = T0.minusSeconds(600);

    var scheduled = scheduleContinue(room, T0, close);

    assertThat(scheduled.getStatusCode()).as(scheduled.getBody()).isEqualTo(HttpStatus.OK);
    assertThat(eventCount(room, "scheduled")).isEqualTo(1);
    JsonNode state = body(scheduled);
    assertThat(state.get("retentionMode").asText()).isEqualTo("continue");
    assertThat(state.get("retention").get("status").asText()).isEqualTo("open");
    assertThat(state.get("retention").get("closeAt").asText()).isEqualTo(close.toString());
    assertThat(locked(room)).isTrue();

    // A start at or before the close is refused; a later one is accepted.
    assertThat(reschedule(room, close).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(reschedule(room, close.minusSeconds(5)).getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(reschedule(room, T0.plusSeconds(300)).getStatusCode()).isEqualTo(HttpStatus.OK);
    // The mode and the close do not change once scheduled.
    assertThat(freshSchedule(room, T0).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(body(freshSchedule(room, T0)).get("error").asText()).isEqualTo("mode_locked");
    var newClose = scheduleContinue(room, T0, close.minusSeconds(60));
    assertThat(newClose.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(eventCount(room, "scheduled")).isEqualTo(1);
    assertThat(eventCount(room, "rescheduled")).isEqualTo(1);
    assertThat(state(room, room.commissioner()).get("retention").get("closeAt").asText())
        .isEqualTo(close.toString());
  }

  @Test
  void aFreshScheduleIgnoresPreviousSquadsOpensNoWindowAndLeavesEveryPlayerInThePool() {
    Room room = continueRoom(12);
    clock.freeze(T0.minusSeconds(60));

    var scheduled = freshSchedule(room, T0);
    assertThat(scheduled.getStatusCode()).as(scheduled.getBody()).isEqualTo(HttpStatus.OK);
    assertThat(body(scheduled).get("retentionMode").asText()).isEqualTo("fresh");
    assertThat(body(scheduled).has("retention")).isFalse();
    assertThat(outcome(retain(room, room.manager(0), List.of(pool(room).get(0)))))
        .isEqualTo("rejected:retention_closed");
    assertThat(locked(room)).isFalse();

    clock.freeze(T0);
    tick();

    JsonNode live = state(room, room.commissioner());
    assertThat(live.get("phase").asText()).isEqualTo("live");
    assertThat(live.get("lotCount").asInt()).isEqualTo(12);
    assertThat(live.get("cards")).isEmpty();
    assertThat(live.has("rtm")).isFalse();
    for (JsonNode s : live.get("standings")) {
      assertThat(s.get("purse").asLong()).isEqualTo(1000);
      assertThat(s.get("squad")).isEmpty();
    }
    assertThat(eventCount(room, "retention_closed")).isZero();
  }

  // ---- AC-3: picks ----

  @Test
  void picksAreCheckedAgainstOwnershipTheLimitAndTheTagLimitAndStayEditableUntilClose() {
    Room room = continueRoom(12);
    clock.freeze(T0.minusSeconds(3600));
    scheduleContinue(room, T0, T0.minusSeconds(600));
    List<UUID> pool = pool(room);

    assertThat(outcome(retain(room, room.manager(0), List.of(pool.get(3)))))
        .isEqualTo("rejected:not_own_player");
    assertThat(outcome(retain(room, room.manager(0), List.of(pool.get(0), pool.get(1)))))
        .isEqualTo("rejected:tag_limit");
    assertThat(
            outcome(retain(room, room.manager(0), List.of(pool.get(0), pool.get(2), pool.get(1)))))
        .isEqualTo("rejected:retention_limit");
    assertThat(outcome(retain(room, room.manager(0), List.of(pool.get(0), pool.get(0)))))
        .isEqualTo("rejected:duplicate_pick");
    assertThat(outcome(retain(room, room.manager(2), List.of())))
        .isEqualTo("rejected:no_previous_squad");
    assertThat(eventCount(room, "retention_saved")).isZero();

    assertThat(outcome(retain(room, room.manager(0), List.of(pool.get(0))))).isEqualTo("accepted");
    JsonNode mine = state(room, room.manager(0)).get("retention").get("mine");
    assertThat(mine.get("used").asInt()).isEqualTo(1);
    assertThat(mine.get("cards").asInt()).isEqualTo(1);
    assertThat(mine.get("cost").asLong()).isEqualTo(40);
    assertThat(mine.get("purseAfter").asLong()).isEqualTo(960);
    assertThat(mine.get("tags").get(0).get("tag").asText()).isEqualTo("capped");
    assertThat(mine.get("tags").get(0).get("used").asInt()).isEqualTo(1);

    // "Lock in" saves but does not finish: the picks can be replaced until the close.
    assertThat(outcome(retain(room, room.manager(0), List.of(pool.get(2), pool.get(1)))))
        .isEqualTo("accepted");
    assertThat(state(room, room.manager(0)).get("retention").get("mine").get("used").asInt())
        .isEqualTo(2);
    assertThat(eventCount(room, "retention_saved")).isEqualTo(2);
  }

  @Test
  void aRequestWithMoreThanASquadsWorthOfPlayerIdsIsRefusedBeforeAnyCheckAndLogsNothing() {
    Room room = continueRoom(12);
    clock.freeze(T0.minusSeconds(3600));
    scheduleContinue(room, T0, T0.minusSeconds(600));
    List<UUID> many =
        java.util.stream.IntStream.range(0, 61).mapToObj(i -> UUID.randomUUID()).toList();

    var response = retain(room, room.manager(0), many);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(eventCount(room, "retention_saved")).isZero();
  }

  @Test
  void picksArePrivateToTheFranchiseAndTheCommissionerUntilTheWindowCloses() {
    Room room = continueRoom(12);
    clock.freeze(T0.minusSeconds(3600));
    scheduleContinue(room, T0, T0.minusSeconds(600));
    retain(room, room.manager(0), List.of(pool(room).get(0)));

    JsonNode other = state(room, room.manager(1)).get("retention");
    assertThat(other.has("franchises")).isFalse();
    assertThat(other.get("players")).hasSize(2);
    JsonNode commissioner = state(room, room.commissioner()).get("retention");
    assertThat(commissioner.get("franchises")).hasSize(2);
    for (JsonNode f : commissioner.get("franchises")) {
      boolean f0 = f.get("franchiseId").asText().equals(room.franchise(0).toString());
      assertThat(f.get("picks")).hasSize(f0 ? 1 : 0);
    }
    assertThat(commissioner.get("players")).hasSize(5);

    for (JsonNode e : events(room, room.manager(1), 0).get("events")) {
      if (e.get("kind").asText().equals("retention_saved")) {
        assertThat(e.get("payload").has("players")).isFalse();
      }
    }
    boolean seen = false;
    for (JsonNode e : events(room, room.manager(0), 0).get("events")) {
      if (e.get("kind").asText().equals("retention_saved")) {
        assertThat(e.get("payload").get("players")).hasSize(1);
        seen = true;
      }
    }
    assertThat(seen).isTrue();
  }

  @Test
  void whoSavedPicksIsHiddenFromOtherManagersInTheReplayAndAuditWhileTheWindowIsOpen() {
    Room room = continueRoom(12);
    clock.freeze(T0.minusSeconds(3600));
    scheduleContinue(room, T0, T0.minusSeconds(600));
    retain(room, room.manager(0), List.of(pool(room).get(0)));
    String f0 = room.franchise(0).toString();

    // Another manager: the row is there, but it names nobody.
    for (JsonNode e : events(room, room.manager(1), 0).get("events")) {
      if (e.get("kind").asText().equals("retention_saved")) {
        assertThat(e.hasNonNull("franchiseId")).isFalse();
      }
    }
    for (JsonNode e :
        body(get(room.manager(1), auction(room, "/audit?kind=admin"))).get("entries")) {
      if (e.get("kind").asText().equals("retention_saved")) {
        assertThat(e.hasNonNull("franchiseId")).isFalse();
      }
    }
    // The saving manager and the Commissioner still see it.
    for (Person who : List.of(room.manager(0), room.commissioner())) {
      int seen = 0;
      for (JsonNode e : events(room, who, 0).get("events")) {
        if (e.get("kind").asText().equals("retention_saved")) {
          assertThat(e.get("franchiseId").asText()).isEqualTo(f0);
          seen++;
        }
      }
      for (JsonNode e : body(get(who, auction(room, "/audit?kind=admin"))).get("entries")) {
        if (e.get("kind").asText().equals("retention_saved")) {
          assertThat(e.get("franchiseId").asText()).isEqualTo(f0);
          seen++;
        }
      }
      assertThat(seen).isEqualTo(2);
    }

    // Once the window closes it is no longer secret.
    clock.freeze(T0.minusSeconds(600));
    tick();
    for (JsonNode e : events(room, room.manager(1), 0).get("events")) {
      if (e.get("kind").asText().equals("retention_saved")) {
        assertThat(e.get("franchiseId").asText()).isEqualTo(f0);
      }
    }
  }

  @Test
  void theScheduledEventNeverCarriesPreviousSquadsToAManagerOrABroadcast() {
    Room room = continueRoom(12);
    clock.freeze(T0.minusSeconds(3600));
    scheduleContinue(room, T0, T0.minusSeconds(600));

    for (Person who : List.of(room.manager(0), room.manager(1), room.commissioner())) {
      boolean seen = false;
      for (JsonNode e : events(room, who, 0).get("events")) {
        if (e.get("kind").asText().equals("scheduled")) {
          seen = true;
          assertThat(e.get("payload").has("snapshot")).isFalse();
          assertThat(e.get("payload").get("mode").asText()).isEqualTo("continue");
          assertThat(e.get("payload").get("closeAt").asText())
              .isEqualTo(T0.minusSeconds(600).toString());
        }
      }
      assertThat(seen).isTrue();
    }
    // The stored event keeps the snapshot, so a restart still rebuilds the window.
    assertThat(fromLog(room).retention().snapshot().players()).hasSize(5);
  }

  @Test
  void thePurseIsLockedOnceAContinueScheduleExistsSoRetentionIsChargedAgainstWhatWasCheckedWith() {
    Room room = continueRoom(12);
    clock.freeze(T0.minusSeconds(3600));
    scheduleContinue(room, T0, T0.minusSeconds(600));

    ObjectNode config =
        (ObjectNode) body(get(room.commissioner(), "/api/rooms/" + room.id())).get("config");
    long version = configVersion(room.commissioner(), room.id());
    config.put("purse", 500);
    var cut =
        put(
            room.commissioner(),
            "/api/rooms/" + room.id() + "/config",
            Map.of("version", version, "config", config));
    assertThat(cut.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(body(cut).get("error").asText()).isEqualTo("room_locked");

    // Other settings still save, and the purse can be sent back unchanged.
    config.put("purse", 1000).put("name", "Renamed");
    var same =
        put(
            room.commissioner(),
            "/api/rooms/" + room.id() + "/config",
            Map.of("version", version, "config", config));
    assertThat(same.getStatusCode()).as(same.getBody()).isEqualTo(HttpStatus.OK);
  }

  @Test
  void squadAndConfigSavesTakeTheRoomLockSoTheScheduleSnapshotCannotMissOne() throws Exception {
    Room room = continueRoom(12);
    UUID roomId = UUID.fromString(room.id());
    List<UUID> pool = pool(room);
    var squadSave =
        new java.util.concurrent.atomic.AtomicReference<
            java.util.concurrent.CompletableFuture<
                org.springframework.http.ResponseEntity<String>>>();
    var configSave =
        new java.util.concurrent.atomic.AtomicReference<
            java.util.concurrent.CompletableFuture<
                org.springframework.http.ResponseEntity<String>>>();
    ObjectNode config =
        (ObjectNode) body(get(room.commissioner(), "/api/rooms/" + room.id())).get("config");
    long version = configVersion(room.commissioner(), room.id());
    config.put("name", "Renamed");

    // The schedule holds this lock while it reads the inputs and marks the room scheduled.
    new org.springframework.transaction.support.TransactionTemplate(txManager)
        .executeWithoutResult(
            status -> {
              jdbc.queryForList("SELECT id FROM rooms WHERE id = ? FOR UPDATE", roomId);
              squadSave.set(
                  java.util.concurrent.CompletableFuture.supplyAsync(
                      () -> previous(room, 1, pool.subList(3, 4), 25)));
              configSave.set(
                  java.util.concurrent.CompletableFuture.supplyAsync(
                      () ->
                          put(
                              room.commissioner(),
                              "/api/rooms/" + room.id() + "/config",
                              Map.of("version", version, "config", config))));
              try {
                Thread.sleep(700);
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
              }
              assertThat(squadSave.get().isDone()).isFalse();
              assertThat(configSave.get().isDone()).isFalse();
            });

    assertThat(squadSave.get().get(10, java.util.concurrent.TimeUnit.SECONDS).getStatusCode())
        .isEqualTo(HttpStatus.OK);
    assertThat(configSave.get().get(10, java.util.concurrent.TimeUnit.SECONDS).getStatusCode())
        .isEqualTo(HttpStatus.OK);
  }

  @Test
  void poolEditsAndDeletesWaitOnTheRoomLockSoAScheduleCannotLoseAFrozenPlayer() throws Exception {
    Room room = continueRoom(12);
    UUID roomId = UUID.fromString(room.id());
    UUID held = pool(room).get(0);
    String players = "/api/rooms/" + room.id() + "/pool/players/" + held;
    int version =
        body(get(room.commissioner(), "/api/rooms/" + room.id() + "/pool")).get("version").asInt();
    var removal =
        new java.util.concurrent.atomic.AtomicReference<
            java.util.concurrent.CompletableFuture<
                org.springframework.http.ResponseEntity<String>>>();

    // The schedule holds the room lock and freezes the previous squads before it commits.
    new org.springframework.transaction.support.TransactionTemplate(txManager)
        .executeWithoutResult(
            status -> {
              jdbc.queryForList("SELECT id FROM rooms WHERE id = ? FOR UPDATE", roomId);
              removal.set(
                  java.util.concurrent.CompletableFuture.supplyAsync(
                      () -> delete(room.commissioner(), players + "?version=" + version)));
              try {
                Thread.sleep(700);
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
              }
              assertThat(removal.get().isDone()).isFalse();
              jdbc.update("UPDATE rooms SET retention_locked = true WHERE id = ?", roomId);
            });

    var response = removal.get().get(10, java.util.concurrent.TimeUnit.SECONDS);
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(body(response).get("error").asText()).isEqualTo("room_locked");
    assertThat(pool(room)).contains(held);
    assertThat(
            jdbc.queryForObject(
                "SELECT count(*) FROM room_previous_squads WHERE room_id = ? AND pool_player_id = ?",
                Integer.class,
                roomId,
                held))
        .isEqualTo(1);
  }

  @Test
  void theFirstAuditPageStaysWithinItsSizeAndTheRoomLogRowsContinueUnderTheSameCursor() {
    Room room = continueRoom(12);
    clock.freeze(T0.minusSeconds(3600));
    scheduleContinue(room, T0, T0.minusSeconds(600));
    retain(room, room.manager(0), List.of(pool(room).get(0)));

    List<String> all = new java.util.ArrayList<>();
    long after = 0;
    int pages = 0;
    boolean more = true;
    while (more) {
      JsonNode page =
          body(get(room.commissioner(), auction(room, "/audit?kind=admin&limit=2&after=" + after)));
      assertThat(page.get("entries").size()).isLessThanOrEqualTo(2);
      page.get("entries").forEach(e -> all.add(e.get("kind").asText()));
      after = page.get("lastSeq").asLong();
      more = page.get("more").asBoolean();
      assertThat(++pages).isLessThan(10);
    }

    // The retention setting and two previous squads from the room log, then the event log.
    assertThat(all)
        .containsExactly(
            "retention_config_saved",
            "retention_squad_saved",
            "retention_squad_saved",
            "scheduled",
            "retention_saved");
    JsonNode whole = body(get(room.commissioner(), auction(room, "/audit?kind=admin")));
    assertThat(whole.get("entries").findValuesAsText("kind")).containsExactlyElementsOf(all);
  }

  // ---- AC-4, AC-5, AC-6: the close and go-live ----

  @Test
  void theCloseInstantAppliesSelectionsWithNoRequestAndGoLiveSeedsPursesSquadsAndTheLotQueue() {
    Room room = continueRoom(12);
    clock.freeze(T0.minusSeconds(3600));
    scheduleContinue(room, T0, T0.minusSeconds(600));
    List<UUID> pool = pool(room);
    retain(room, room.manager(0), List.of(pool.get(2)));
    // F1 keeps both of its players: one "capped" and one that is not.
    retain(room, room.manager(1), List.of(pool.get(3), pool.get(4)));

    clock.freeze(T0.minusSeconds(600));
    tick();

    assertThat(eventCount(room, "retention_closed")).isEqualTo(1);
    JsonNode closed = state(room, room.commissioner());
    assertThat(closed.get("retention").get("status").asText()).isEqualTo("closed");
    assertThat(closed.get("phase").asText()).isEqualTo("scheduled");
    assertThat(outcome(retain(room, room.manager(0), List.of(pool.get(0)))))
        .isEqualTo("rejected:retention_closed");
    assertThat(outcome(control(room, "close_retention"))).isEqualTo("rejected:retention_closed");
    tick();
    assertThat(eventCount(room, "retention_closed")).isEqualTo(1);
    // Cards are R minus what was kept: F0 kept 1, F1 kept 2, the new franchise has none.
    JsonNode cards = closed.get("cards");
    assertThat(cardsOf(cards, room.franchise(0))).isEqualTo(1);
    assertThat(cardsOf(cards, room.franchise(1))).isZero();
    assertThat(cardsOf(cards, room.franchise(2))).isEqualTo(-1);
    // Everyone sees the closed window's totals.
    assertThat(state(room, room.manager(2)).get("retention").get("franchises")).hasSize(2);

    clock.freeze(T0);
    tick();

    JsonNode live = state(room, room.commissioner());
    assertThat(live.get("phase").asText()).isEqualTo("live");
    assertThat(live.get("lotCount").asInt()).isEqualTo(12 - 3);
    for (JsonNode s : live.get("standings")) {
      UUID f = UUID.fromString(s.get("franchiseId").asText());
      if (f.equals(room.franchise(0))) {
        assertThat(s.get("purse").asLong()).isEqualTo(1000 - 40);
        assertThat(s.get("squad")).hasSize(1);
        assertThat(s.get("squad").get(0).get("retained").asBoolean()).isTrue();
        assertThat(s.get("squad").get(0).get("price").asLong()).isEqualTo(40);
      } else if (f.equals(room.franchise(1))) {
        assertThat(s.get("purse").asLong()).isEqualTo(1000 - 50);
        assertThat(s.get("squad")).hasSize(2);
      } else {
        assertThat(s.get("purse").asLong()).isEqualTo(1000);
        assertThat(s.get("squad")).isEmpty();
      }
    }
    // The retained players are not played: lot 1 is the first pool player nobody kept.
    assertThat(live.get("lot").get("playerId").asText()).isEqualTo(pool.get(0).toString());
    assertThat(locked(room)).isFalse();
    assertRestartRestores(room);
  }

  @Test
  void anEarlyCloseByTheCommissionerAppliesTheSelectionsOnceAndNotAManager() {
    Room room = continueRoom(12);
    clock.freeze(T0.minusSeconds(3600));
    scheduleContinue(room, T0, T0.minusSeconds(600));
    retain(room, room.manager(0), List.of(pool(room).get(2)));

    assertThat(
            controlAs(room, room.manager(0), UUID.randomUUID(), "close_retention").getStatusCode())
        .isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(eventCount(room, "retention_closed")).isZero();
    // Start now is refused while the window is open.
    assertThat(outcome(control(room, "start_now"))).isEqualTo("rejected:retention_open");

    assertThat(outcome(control(room, "close_retention"))).isEqualTo("accepted");
    assertThat(eventCount(room, "retention_closed")).isEqualTo(1);
    assertThat(state(room, room.commissioner()).get("retention").get("status").asText())
        .isEqualTo("closed");
    assertThat(outcome(control(room, "close_retention"))).isEqualTo("rejected:retention_closed");
    assertThat(eventCount(room, "retention_closed")).isEqualTo(1);
    JsonNode audit = body(get(room.commissioner(), auction(room, "/audit?kind=admin")));
    assertThat(audit.get("entries").findValuesAsText("kind"))
        .contains("scheduled", "retention_saved", "retention_closed");
    JsonNode closeEntry = null;
    for (JsonNode e : audit.get("entries")) {
      if (e.get("kind").asText().equals("retention_closed")) {
        closeEntry = e;
      }
    }
    assertThat(closeEntry.get("detail").get("early").asBoolean()).isTrue();
  }

  // ---- AC-6: audit ----

  @Test
  void theAdminAuditListsTheScheduleAndEveryRetentionActionWithTheRoomLogFirst() {
    Room room = continueRoom(12);
    clock.freeze(T0.minusSeconds(3600));
    scheduleContinue(room, T0, T0.minusSeconds(600));

    JsonNode entries =
        body(get(room.manager(1), auction(room, "/audit?kind=admin"))).get("entries");

    // Two previous squads and one retention setting were saved before the schedule.
    assertThat(entries.get(0).get("kind").asText()).startsWith("retention_");
    long roomLog = 0;
    JsonNode scheduled = null;
    for (JsonNode e : entries) {
      String kind = e.get("kind").asText();
      if (kind.equals("retention_squad_saved") || kind.equals("retention_config_saved")) {
        roomLog++;
        assertThat(e.get("seq").asLong()).isNegative();
      }
      if (kind.equals("scheduled")) {
        scheduled = e;
      }
    }
    assertThat(roomLog).isEqualTo(3);
    assertThat(scheduled.get("detail").get("mode").asText()).isEqualTo("continue");
    assertThat(scheduled.get("detail").get("closeAt").asText())
        .isEqualTo(T0.minusSeconds(600).toString());
    assertThat(body(get(room.manager(1), auction(room, "/audit?kind=rtm"))).get("entries"))
        .isEmpty();
  }

  @Test
  void
      aManagerSeesNoFranchiseOrCountOnPreviousSquadRowsUntilTheWindowClosesAndTheCommissionerAlwaysDoes() {
    Room room = continueRoom(12);
    clock.freeze(T0.minusSeconds(3600));
    scheduleContinue(room, T0, T0.minusSeconds(600));

    for (JsonNode e :
        body(get(room.manager(1), auction(room, "/audit?kind=admin"))).get("entries")) {
      if (e.get("kind").asText().equals("retention_squad_saved")) {
        assertThat(e.has("franchiseId")).isFalse();
        assertThat(e.get("detail").has("count")).isFalse();
      }
    }
    long seen = 0;
    for (JsonNode e :
        body(get(room.commissioner(), auction(room, "/audit?kind=admin"))).get("entries")) {
      if (e.get("kind").asText().equals("retention_squad_saved")) {
        assertThat(e.get("franchiseId").asText()).isNotEmpty();
        assertThat(e.get("detail").get("count").asInt()).isPositive();
        seen++;
      }
    }
    assertThat(seen).isEqualTo(2);

    clock.freeze(T0.minusSeconds(600));
    tick();
    for (JsonNode e :
        body(get(room.manager(1), auction(room, "/audit?kind=admin"))).get("entries")) {
      if (e.get("kind").asText().equals("retention_squad_saved")) {
        assertThat(e.get("franchiseId").asText()).isNotEmpty();
        assertThat(e.get("detail").get("count").asInt()).isPositive();
      }
    }
  }

  // ---- AC-20: pool minimum ----

  @Test
  void aCloseThatLeavesTheRemainingPoolBelowTheMinimumWarnsOnceAndGoLiveStillRefuses() {
    Room room = room(3, 5);
    retentionConfig(room, 4, 4, "custom");
    previous(room, 0, pool(room).subList(0, 4), 10);
    clock.freeze(T0.minusSeconds(3600));
    scheduleContinue(room, T0, T0.minusSeconds(600));
    retain(room, room.manager(0), pool(room).subList(0, 4));

    clock.freeze(T0.minusSeconds(600));
    tick();

    // 5 players, 4 kept: 1 is left and the two franchises that kept nothing need 2.
    assertThat(eventCount(room, "retention_closed")).isEqualTo(1);
    assertThat(eventCount(room, "pool_short")).isEqualTo(1);
    assertThat(state(room, room.commissioner()).get("retention").get("poolShort").asText())
        .isNotEmpty();
    JsonNode audit = body(get(room.commissioner(), auction(room, "/audit?kind=admin")));
    assertThat(audit.get("entries").findValuesAsText("kind")).contains("pool_short");
    assertThat(fromLog(room).retention().poolShort()).isNotEmpty();
    // R-17: the warning is the Commissioner's. A manager gets no poolShort in state, no audit row
    // and no reason in the event feed.
    assertThat(state(room, room.manager(1)).get("retention").has("poolShort")).isFalse();
    JsonNode managerAudit = body(get(room.manager(1), auction(room, "/audit?kind=admin")));
    assertThat(managerAudit.get("entries").findValuesAsText("kind"))
        .contains("retention_closed")
        .doesNotContain("pool_short");
    JsonNode managerEvents = body(get(room.manager(1), auction(room, "/events?after=0")));
    for (JsonNode e : managerEvents.get("events")) {
      if (e.get("kind").asText().equals("pool_short")) {
        assertThat(e.get("payload").has("reason")).isFalse();
      }
    }
    JsonNode commissionerEvents = body(get(room.commissioner(), auction(room, "/events?after=0")));
    assertThat(commissionerEvents.get("events").findValuesAsText("reason")).isNotEmpty();

    clock.freeze(T0);
    tick();
    assertThat(phase(room)).isEqualTo("scheduled");
    assertThat(eventCount(room, "start_refused")).isEqualTo(1);
    assertThat(state(room, room.commissioner()).get("startRefusal").asText()).isNotEmpty();
  }

  @Test
  void aRemovedFranchisesPicksDoNotCountAgainstThePoolSoTheCloseWarnsOfNothingFalse() {
    Room room = room(3, 5);
    retentionConfig(room, 4, 4, "custom");
    previous(room, 0, pool(room).subList(0, 4), 10);
    clock.freeze(T0.minusSeconds(3600));
    scheduleContinue(room, T0, T0.minusSeconds(600));
    retain(room, room.manager(0), pool(room).subList(0, 4));
    jdbc.update("DELETE FROM franchises WHERE id = ?", room.franchise(0));

    clock.freeze(T0.minusSeconds(600));
    tick();

    // The removed franchise keeps nothing at go-live, so all 5 players stay for the 2 left.
    assertThat(eventCount(room, "retention_closed")).isEqualTo(1);
    assertThat(eventCount(room, "pool_short")).isZero();
    assertThat(state(room, room.commissioner()).get("retention").has("poolShort")).isFalse();
    clock.freeze(T0);
    tick();
    assertThat(phase(room)).isEqualTo("live");
    assertThat(eventCount(room, "start_refused")).isZero();
  }

  @Test
  void retainedPlayersFillSquadPlacesSoTheyCountTowardThePoolMinimum() {
    Room room = room(3, 6);
    retentionConfig(room, 4, 4, "custom");
    previous(room, 0, pool(room).subList(0, 4), 10);
    clock.freeze(T0.minusSeconds(3600));
    scheduleContinue(room, T0, T0.minusSeconds(600));
    retain(room, room.manager(0), pool(room).subList(0, 4));

    clock.freeze(T0.minusSeconds(600));
    tick();

    // 6 players, 4 kept: the first franchise's place is filled, so the 2 left fill the other two.
    assertThat(eventCount(room, "pool_short")).isZero();
    clock.freeze(T0);
    tick();
    assertThat(phase(room)).isEqualTo("live");
    assertThat(eventCount(room, "start_refused")).isZero();
  }

  @Test
  void thePoolWarningIsComputedOnReadSoItClearsOnceThePoolIsFixed() {
    Room room = room(3, 5);
    retentionConfig(room, 4, 4, "custom");
    previous(room, 0, pool(room).subList(0, 4), 10);
    clock.freeze(T0.minusSeconds(3600));
    scheduleContinue(room, T0, T0.minusSeconds(600));
    retain(room, room.manager(0), pool(room).subList(0, 4));
    clock.freeze(T0.minusSeconds(600));
    tick();
    assertThat(state(room, room.commissioner()).get("retention").get("poolShort").asText())
        .isNotEmpty();

    jdbc.update(
        "INSERT INTO room_pool_players (id, room_id, source_player_id, origin, name, country,"
            + " role_key, tag_keys, base_price, set_name, provider_player_id, position)"
            + " SELECT gen_random_uuid(), room_id, NULL, 'added', 'Extra', 'Chile', 'BAT', '{}',"
            + " 20, set_order[1], NULL, 99 FROM room_pools WHERE room_id = ?",
        UUID.fromString(room.id()));

    assertThat(state(room, room.commissioner()).get("retention").has("poolShort")).isFalse();
    clock.freeze(T0);
    tick();
    assertThat(phase(room)).isEqualTo("live");
  }

  @Test
  void aBigEnoughPoolLogsNoWarning() {
    Room room = continueRoom(12);
    clock.freeze(T0.minusSeconds(3600));
    scheduleContinue(room, T0, T0.minusSeconds(600));
    retain(room, room.manager(0), List.of(pool(room).get(2)));

    clock.freeze(T0.minusSeconds(600));
    tick();

    assertThat(eventCount(room, "pool_short")).isZero();
    assertThat(state(room, room.commissioner()).get("retention").has("poolShort")).isFalse();
  }

  // ---- AC-6: restart; the pool guard ----

  @Test
  void theWindowAndItsCloseInstantSurviveARestartAndPoolEditsToPreviousPlayersAreRefused() {
    Room room = continueRoom(12);
    clock.freeze(T0.minusSeconds(3600));
    scheduleContinue(room, T0, T0.minusSeconds(600));
    retain(room, room.manager(0), List.of(pool(room).get(2)));

    AuctionState log = fromLog(room);
    assertThat(log.retention().open()).isTrue();
    assertThat(log.retention().closeAt()).isEqualTo(T0.minusSeconds(600));
    assertThat(log.retention().picks().get(room.franchise(0))).containsExactly(pool(room).get(2));
    assertRestartRestores(room);

    // A previous-squad player cannot be removed while the schedule holds it.
    int version =
        body(get(room.commissioner(), "/api/rooms/" + room.id() + "/pool")).get("version").asInt();
    String players = "/api/rooms/" + room.id() + "/pool/players/";
    var removed = delete(room.commissioner(), players + pool(room).get(0) + "?version=" + version);
    assertThat(removed.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    // A player nobody holds can still go.
    var free = delete(room.commissioner(), players + pool(room).get(11) + "?version=" + version);
    assertThat(free.getStatusCode()).isEqualTo(HttpStatus.OK);
    var reset =
        post(
            room.commissioner(),
            "/api/rooms/" + room.id() + "/pool/reset",
            Map.of("version", version + 1));
    assertThat(reset.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
  }
}
