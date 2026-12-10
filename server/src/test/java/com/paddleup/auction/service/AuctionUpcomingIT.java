package com.paddleup.auction.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.paddleup.auction.AbstractAuctionIT;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * AC-1, AC-2, AC-4: the state a client reads carries the upcoming lots, built from the live queue.
 * The room has six lots over three sets: lots 1-2, 3-4 and 5-6.
 */
class AuctionUpcomingIT extends AbstractAuctionIT {

  private JsonNode view(Room room) {
    return state(room, room.commissioner());
  }

  private static List<Integer> nos(JsonNode state) {
    List<Integer> out = new ArrayList<>();
    state.get("upcoming").forEach(l -> out.add(l.get("no").asInt()));
    return out;
  }

  /** The open lot closes unsold and its gap passes: the next lot is open. */
  private void leaveUnsold() {
    advance(20);
    tick();
    advance(5);
    tick();
  }

  @Test
  void midSetTheSnapshotHoldsTheRestOfTheSetAndTheWholeNextSet() {
    Room room = room(2, 6);
    goLive(room);

    JsonNode s = view(room);

    assertThat(nos(s)).containsExactly(2, 3, 4);
    assertThat(s.get("upcomingLastSet").asBoolean()).isFalse();
    JsonNode first = s.get("upcoming").get(0);
    assertThat(first.get("name").asText()).isEqualTo("Player 2");
    assertThat(first.get("role").asText()).isEqualTo("BAT");
    assertThat(first.get("basePrice").asLong()).isEqualTo(20);
    assertThat(first.get("tags")).isEmpty();
    assertThat(first.get("set").asText()).isEqualTo(s.get("lot").get("set").asText());
    assertThat(s.get("upcoming").get(1).get("set").asText())
        .isNotEqualTo(first.get("set").asText());
  }

  @Test
  void everyMemberSeesTheSameList() {
    Room room = room(2, 6);
    goLive(room);

    assertThat(state(room, room.manager(0)).get("upcoming")).isEqualTo(view(room).get("upcoming"));
    assertThat(state(room, room.manager(1)).get("upcoming")).isEqualTo(view(room).get("upcoming"));
  }

  @Test
  void theListFollowsEachLotChange() {
    Room room = room(2, 6);
    goLive(room);

    leaveUnsold();
    assertThat(nos(view(room))).containsExactly(3, 4);
    leaveUnsold();
    assertThat(nos(view(room))).containsExactly(4, 5, 6);
    leaveUnsold();
    assertThat(nos(view(room))).containsExactly(5, 6);
  }

  @Test
  void inTheLastSetItHoldsOnlyTheRestOfThatSetAndSaysSo() {
    Room room = room(2, 6);
    goLive(room);
    for (int i = 0; i < 4; i++) {
      leaveUnsold();
    }

    JsonNode s = view(room);

    assertThat(s.get("lot").get("no").asInt()).isEqualTo(5);
    assertThat(nos(s)).containsExactly(6);
    assertThat(s.get("upcomingLastSet").asBoolean()).isTrue();
  }

  @Test
  void aSkippedLotIsNotInTheList() {
    Room room = room(2, 6);
    goLive(room);
    leaveUnsold();
    assertThat(outcome(control(room, "skip", "lot", 2))).isEqualTo("accepted");

    // Lot 2 is closed; its set is the current one, so the list is the whole next set.
    assertThat(nos(view(room))).containsExactly(3, 4);
  }

  @Test
  void aReopenedLotSitsFirstUnderItsNewNumber() {
    Room room = room(2, 6);
    goLive(room);
    bid(room, room.manager(0), 1, 20);
    advance(10);
    tick();
    advance(5);
    tick();
    assertThat(outcome(control(room, "reopen", "lot", 1, "reason", "Wrong player")))
        .isEqualTo("accepted");

    JsonNode s = view(room);

    assertThat(nos(s)).containsExactly(7, 3, 4);
    assertThat(s.get("upcoming").get(0).get("name").asText()).isEqualTo("Player 1");
    assertThat(s.get("upcoming").get(0).get("basePrice").asLong()).isEqualTo(20);
    assertThat(s.get("upcoming").get(0).get("reopened").asBoolean()).isTrue();
    assertThat(s.get("upcoming").get(1).get("reopened").asBoolean()).isFalse();
  }

  @Test
  void theListIsEmptyOnceTheMainRoundIsDoneAndInTheAcceleratedRound() {
    Room room = room(2, 6);
    goLive(room);
    for (int i = 0; i < 6; i++) {
      leaveUnsold();
    }
    JsonNode done = view(room);
    assertThat(done.get("phase").asText()).isEqualTo("main_done");
    assertThat(done.get("upcoming")).isEmpty();
    assertThat(done.get("upcomingLastSet").asBoolean()).isFalse();

    control(room, "open_round");
    picks(room, room.manager(0), List.of(5));
    picks(room, room.manager(1), List.of(5));
    assertThat(outcome(control(room, "end_round"))).isEqualTo("accepted");
    advance(5);
    tick();

    JsonNode accel = view(room);
    assertThat(accel.get("round").asText()).isEqualTo("accelerated");
    assertThat(accel.get("upcoming")).isEmpty();
    assertThat(accel.get("upcomingLastSet").asBoolean()).isFalse();
  }
}
