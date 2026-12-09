package com.paddleup;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.paddleup.auction.AbstractAuctionIT;
import com.paddleup.packs.dto.PackDto;
import com.paddleup.packs.dto.PresetDto;
import com.paddleup.packs.dto.RuleDto;
import com.paddleup.packs.service.PackService;
import com.paddleup.rooms.service.ScoringRoomPort;
import com.paddleup.scoring.service.MatchStatsService;
import com.paddleup.scoring.service.ScoringService;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.util.LinkedMultiValueMap;

/**
 * NFR-12, the P0 exit check: one scripted season cycle on the stub football pack, over the public
 * REST API and the auction runner (only the match fixture and the repeat recomputes call the
 * services directly), with zero core changes. A Commissioner creates the room from the pack's
 * preset, managers join by invite code, an app admin imports the season pool, the auction runs to
 * its end (sold lots, unsold lots, a refused bid, the summary and the audit log), the Commissioner
 * enters a manual stat sheet, and the standings, the match view and the point breakdown show totals
 * worked out from the pack's own default rule set.
 *
 * <p>Every role, tag, stat, rule and currency id used below is read from the loaded pack, so the
 * test names no sport itself.
 */
@TestPropertySource(
    properties = {
      "paddleup.packs.dir=src/test/resources/packs/stub",
      "paddleup.admin.emails=agnostic-admin@example.test"
    })
class AgnosticSeasonCycleIT extends AbstractAuctionIT {

  private static final String PACK_ID = "stub-football";
  private static final int LOTS = 6;

  /** The auction clocks the room is saved with; the script advances the clock by these. */
  private static final int OPEN_SECONDS = 20;

  private static final int BID_SECONDS = 10;
  private static final int GAP_SECONDS = 5;

  @Autowired PackService packs;
  @Autowired MatchStatsService matches;
  @Autowired ScoringService scoring;
  @Autowired ScoringRoomPort port;

  // ---- what the pack says ------------------------------------------------------------------

  private PackDto pack() {
    return packs.get(PACK_ID);
  }

  private PresetDto preset() {
    return pack().presets().get(0);
  }

  private RuleDto.RoleConditional keeperRule() {
    return pack().defaultRuleSet().rules().stream()
        .filter(RuleDto.RoleConditional.class::isInstance)
        .map(RuleDto.RoleConditional.class::cast)
        .findFirst()
        .orElseThrow();
  }

  private <T extends RuleDto> T rule(Class<T> type) {
    return pack().defaultRuleSet().rules().stream()
        .filter(type::isInstance)
        .map(type::cast)
        .findFirst()
        .orElseThrow();
  }

  private String restrictedTag() {
    return pack().restrictedCategories().get(0).tag();
  }

  private String freeTag() {
    return pack().tags().stream()
        .map(t -> t.id())
        .filter(id -> !id.equals(restrictedTag()))
        .findFirst()
        .orElseThrow();
  }

  /** Lot 1 is the role the pack's role-conditional rule names; every other lot has another role. */
  private String roleOfLot(int lot) {
    String special = keeperRule().roles().get(0);
    List<String> others =
        pack().roles().stream().map(r -> r.id()).filter(id -> !id.equals(special)).toList();
    return lot == 1 ? special : others.get((lot - 2) % others.size());
  }

  /** Lots 2, 4 and 6 hold the restricted tag; the rest the pack's other tag. */
  private String tagOfLot(int lot) {
    return lot % 2 == 0 ? restrictedTag() : freeTag();
  }

  private long baseOfLot(int lot) {
    return (3 + (lot - 1) % 3) * pack().presets().get(0).incrementLadder().get(0).step();
  }

  private String seasonCsv() {
    var rows = new StringBuilder("name,country,role,tags,base_price,set,provider_id\n");
    for (int lot = 1; lot <= LOTS; lot++) {
      rows.append("Fake ")
          .append(lot)
          .append(",Spain,")
          .append(roleOfLot(lot))
          .append(",")
          .append(tagOfLot(lot))
          .append(",")
          .append(baseOfLot(lot))
          .append(",")
          .append(lot <= 3 ? "Opening" : "Closing")
          .append(",\n");
    }
    return rows.toString();
  }

  // ---- T-1: room, invites, franchises, pool import -----------------------------------------

  private void adminImportsTheSeasonPool() {
    var parts = new LinkedMultiValueMap<String, Object>();
    parts.add("packId", PACK_ID);
    parts.add(
        "file",
        new ByteArrayResource(seasonCsv().getBytes(StandardCharsets.UTF_8)) {
          @Override
          public String getFilename() {
            return "season.csv";
          }
        });
    var headers = new HttpHeaders();
    headers.setContentType(MediaType.MULTIPART_FORM_DATA);
    headers.add(HttpHeaders.COOKIE, signIn("agnostic-admin@example.test"));
    var imported =
        rest.exchange(
            "/api/admin/datasets", HttpMethod.POST, new HttpEntity<>(parts, headers), String.class);
    assertThat(imported.getStatusCode()).as(imported.getBody()).isEqualTo(HttpStatus.CREATED);
    assertThat(body(imported).get("imported").asInt()).isEqualTo(LOTS);
    assertThat(body(imported).get("rows")).isEmpty();
  }

  private UUID franchiseOf(String roomId, Person who) {
    return jdbc.queryForObject(
        "SELECT id FROM franchises WHERE room_id = ? AND owner_user_id = ?",
        UUID.class,
        UUID.fromString(roomId),
        userId(who));
  }

  private Room roomFromThePack() {
    adminImportsTheSeasonPool();
    Person commissioner = person();
    String roomId = createRoom(commissioner, PACK_ID, preset().id());
    JsonNode created = body(get(commissioner, "/api/rooms/" + roomId));
    assertThat(created.get("config").get("currencyCode").asText())
        .isEqualTo(preset().currencyCode());
    assertThat(created.get("config").get("purse").asLong()).isEqualTo(preset().purse());
    List<String> roleIds = new ArrayList<>();
    created.get("packLabels").get("roles").forEach(r -> roleIds.add(r.get("id").asText()));
    assertThat(roleIds)
        .containsExactlyElementsOf(pack().roles().stream().map(r -> r.id()).toList());
    assertThat(created.get("packLabels").get("restrictedCategories").get(0).get("tag").asText())
        .isEqualTo(restrictedTag());

    String code = issueInvite(commissioner, roomId);
    Person a = joinNew(roomId, code, COLOURS.get(0));
    Person b = joinNew(roomId, code, COLOURS.get(1));
    UUID fa = franchiseOf(roomId, a);
    UUID fb = franchiseOf(roomId, b);
    assertThat(fa).isNotEqualTo(fb);
    for (Person manager : List.of(a, b)) {
      assertThat(get(manager, "/api/rooms/" + roomId).getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    // The pool is the imported dataset, validated against the pack's roles and tags.
    JsonNode pool = body(get(commissioner, "/api/rooms/" + roomId + "/pool"));
    assertThat(pool.get("players")).hasSize(LOTS);
    for (JsonNode p : pool.get("players")) {
      assertThat(pack().roles().stream().map(r -> r.id())).contains(p.get("role").asText());
      for (JsonNode tag : p.get("tags")) {
        assertThat(pack().tags().stream().map(t -> t.id())).contains(tag.asText());
      }
    }

    // A small league keeps the scripted auction short: the restricted category allows one player.
    ObjectNode config = (ObjectNode) created.get("config");
    config.put("squadMin", 1).put("squadMax", 3);
    config.putObject("roleMinimums");
    config.put("openSeconds", OPEN_SECONDS).put("bidSeconds", BID_SECONDS);
    config.put("gapSeconds", GAP_SECONDS);
    config.putObject("categoryQuotas").put(pack().restrictedCategories().get(0).id(), 1);
    var saved =
        put(
            commissioner,
            "/api/rooms/" + roomId + "/config",
            Map.of("version", configVersion(commissioner, roomId), "config", config));
    assertThat(saved.getStatusCode()).as(saved.getBody()).isEqualTo(HttpStatus.OK);
    return new Room(roomId, commissioner, List.of(a, b), List.of(fa, fb));
  }

  // ---- T-2: the auction --------------------------------------------------------------------

  private final long[] spentByFranchise = new long[2];

  /** Closes the open lot: a lot with a bid sells after its bid timer, one without goes unsold. */
  private void closeLot(boolean hadBid, int lot) {
    advance(hadBid ? BID_SECONDS : OPEN_SECONDS);
    tick();
    if (lot < LOTS) {
      advance(GAP_SECONDS);
      tick();
    }
  }

  private void runAuction(Room room) {
    goLive(room);
    JsonNode live = state(room, room.commissioner());
    assertThat(live.get("lotCount").asInt()).isEqualTo(LOTS);
    assertThat(live.get("lot").get("name").asText()).isEqualTo("Fake 1");
    assertThat(live.get("config").get("ladder")).hasSize(preset().incrementLadder().size());

    Person a = room.manager(0);
    Person b = room.manager(1);
    for (int lot = 1; lot <= LOTS; lot++) {
      assertThat(state(room, room.commissioner()).get("lot").get("no").asInt()).isEqualTo(lot);
      long base = baseOfLot(lot);
      switch (lot) {
        case 1, 2 -> {
          assertThat(outcome(bid(room, a, lot, base))).isEqualTo("accepted");
          spentByFranchise[0] += base;
          closeLot(true, lot);
        }
        case 4 -> {
          // A already holds a player with the restricted tag, so the eligibility guard refuses.
          assertThat(tagOfLot(lot)).isEqualTo(restrictedTag());
          assertThat(outcome(bid(room, a, lot, base))).isEqualTo("rejected:quota");
          assertThat(outcome(bid(room, b, lot, base))).isEqualTo("accepted");
          spentByFranchise[1] += base;
          closeLot(true, lot);
        }
        case 5 -> {
          assertThat(outcome(bid(room, b, lot, base))).isEqualTo("accepted");
          spentByFranchise[1] += base;
          closeLot(true, lot);
        }
        default -> closeLot(false, lot);
      }
    }
    advance(GAP_SECONDS);
    tick();
    assertThat(state(room, room.commissioner()).get("phase").asText()).isEqualTo("main_done");
    assertThat(outcome(control(room, "end_auction"))).isEqualTo("accepted");
  }

  private void assertSummaryAndAuditLog(Room room) {
    JsonNode end = state(room, room.commissioner());
    assertThat(end.get("unsold")).hasSize(2);
    for (int i = 0; i < 2; i++) {
      String franchiseId = room.franchise(i).toString();
      JsonNode row =
          java.util.stream.StreamSupport.stream(end.get("standings").spliterator(), false)
              .filter(s -> s.get("franchiseId").asText().equals(franchiseId))
              .findFirst()
              .orElseThrow(() -> new AssertionError("no standings row for " + franchiseId));
      assertThat(row.get("squad")).hasSize(2);
      assertThat(row.get("purse").asLong()).isEqualTo(preset().purse() - spentByFranchise[i]);
    }

    for (Person who : List.of(room.manager(0), room.manager(1), room.commissioner())) {
      JsonNode summary = body(get(who, auction(room, "/summary")));
      assertThat(summary.get("lots").asInt()).isEqualTo(LOTS);
      assertThat(summary.get("sold").asInt()).isEqualTo(4);
      assertThat(summary.get("unsold").asInt()).isEqualTo(2);
      assertThat(summary.get("openFlags").asInt()).isZero();
      assertThat(summary.get("franchises")).hasSize(2);
      for (JsonNode f : summary.get("franchises")) {
        assertThat(f.get("flag").asText()).isEqualTo("none");
        assertThat(f.get("squad").asInt()).isEqualTo(2);
        assertThat(f.get("squadShort").asInt()).isZero();
        assertThat(f.get("roleNeeds")).isEmpty();
      }
    }

    // A refused bid is answered and stored (so a resend gets the same answer) but is not an event.
    assertThat(rejectionCount(room)).isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "SELECT reason FROM auction_rejections WHERE room_id = ?",
                String.class,
                UUID.fromString(room.id())))
        .isEqualTo("quota");

    var response = get(room.manager(1), auction(room, "/audit"));
    assertThat(response.getStatusCode()).as(response.getBody()).isEqualTo(HttpStatus.OK);
    JsonNode audit = body(response);
    assertThat(audit.get("more").asBoolean()).isFalse();
    List<String> kinds = new ArrayList<>();
    Set<Long> auditSeqs = new java.util.HashSet<>();
    long previous = 0;
    for (JsonNode e : audit.get("entries")) {
      kinds.add(e.get("kind").asText());
      assertThat(e.get("seq").asLong()).isGreaterThan(previous);
      previous = e.get("seq").asLong();
      auditSeqs.add(previous);
      assertThat(e.get("at").asText()).endsWith("Z");
      assertThat(e.findValue("intentId")).isNull();
      assertThat(e.findValue("actor")).isNull();
    }
    assertThat(kinds.get(0)).isEqualTo("scheduled");
    assertThat(kinds.get(kinds.size() - 1)).isEqualTo("auction_ended");
    assertThat(kinds).contains("auction_started", "main_done");
    // Every business event in the append-only log is an audit entry, in the same order.
    for (String kind :
        List.of("bid_accepted", "lot_sold", "lot_unsold", "main_done", "auction_ended")) {
      assertThat(kinds.stream().filter(kind::equals).count())
          .as(kind)
          .isEqualTo(eventCount(room, kind));
    }
    assertThat(eventCount(room, "bid_accepted")).isEqualTo(4);
    assertThat(eventCount(room, "lot_sold")).isEqualTo(4);
    assertThat(eventCount(room, "lot_unsold")).isEqualTo(2);
    // The audit lists every stored event except the plain clock steps, and the refused bid wrote
    // no event: the log holds exactly the audit entries plus the lot openings and resumptions.
    UUID roomUuid = UUID.fromString(room.id());
    List<Long> auditable =
        jdbc.queryForList(
            "SELECT seq FROM auction_events WHERE room_id = ?"
                + " AND kind NOT IN ('lot_opened', 'lot_resumed') ORDER BY seq",
            Long.class,
            roomUuid);
    assertThat(auditSeqs).containsExactlyInAnyOrderElementsOf(auditable);
    int clockSteps = eventCount(room, "lot_opened") + eventCount(room, "lot_resumed");
    int allEvents =
        jdbc.queryForObject(
            "SELECT count(*) FROM auction_events WHERE room_id = ?", Integer.class, roomUuid);
    assertThat(allEvents).isEqualTo(audit.get("entries").size() + clockSteps);
  }

  // ---- T-3: manual stats, recompute, standings, match view, breakdown ----------------------

  private static Map<String, Object> field(String stat, String eventType, Object value) {
    var m = new LinkedHashMap<String, Object>();
    m.put("stat", stat);
    if (eventType != null) {
      m.put("eventType", eventType);
    }
    m.put("value", value);
    return m;
  }

  /** Records one stat's value; a stat two rules read must get the same value from both. */
  private static void enter(Map<String, BigDecimal> entered, String stat, BigDecimal value) {
    BigDecimal before = entered.put(stat, value);
    assertThat(before == null || before.compareTo(value) == 0).as("value for " + stat).isTrue();
  }

  private BigDecimal bandPoints(RuleDto.BandedRate rate, BigDecimal value) {
    return rate.bands().stream()
        .filter(b -> value.compareTo(b.from()) >= 0 && value.compareTo(b.to()) < 0)
        .map(RuleDto.Band::points)
        .findFirst()
        .orElseThrow();
  }

  private UUID squadPlayer(JsonNode end, UUID franchise, int lot) {
    for (JsonNode s : end.get("standings")) {
      if (s.get("franchiseId").asText().equals(franchise.toString())) {
        for (JsonNode p : s.get("squad")) {
          if (p.get("lot").asInt() == lot) {
            return UUID.fromString(p.get("playerId").asText());
          }
        }
      }
    }
    throw new AssertionError("no lot " + lot + " in squad of " + franchise);
  }

  private List<List<Object>> storedPoints(UUID roomId) {
    return jdbc.query(
        "SELECT match_id, pool_player_id, total FROM scoring_points WHERE room_id = ?"
            + " ORDER BY match_id, pool_player_id",
        (rs, i) ->
            List.<Object>of(
                rs.getString(1), rs.getObject(2), rs.getBigDecimal(3).stripTrailingZeros()),
        roomId);
  }

  private void scoreAMatch(Room room) {
    UUID roomId = UUID.fromString(room.id());
    PackDto pack = pack();
    var perUnit = rule(RuleDto.PerUnit.class);
    var threshold = rule(RuleDto.ThresholdBonus.class);
    var accuracy = rule(RuleDto.BandedRate.class);
    var penalty = rule(RuleDto.EventTypeBonus.class);
    var appearance = rule(RuleDto.AppearanceBonus.class);
    var keeperSaves = (RuleDto.PerUnit) keeperRule().rule();
    assertThat(roleOfLot(4)).isNotEqualTo(keeperRule().roles().get(0));

    UUID dataset = port.ruleInputs(roomId).datasetId();
    Instant start = T0.plusSeconds(30L * 86_400);
    matches.upsertMatch(dataset, "m1", start, "Opener");
    clock.freeze(start.plusSeconds(60));
    JsonNode end = state(room, room.commissioner());
    UUID keeper = squadPlayer(end, room.franchise(0), 1);
    UUID outfield = squadPlayer(end, room.franchise(1), 4);
    String base = "/api/rooms/" + roomId + "/stat-entry/matches/m1/players/";

    // The sheet is the pack's stat schema, one field per stat and event type.
    JsonNode sheet = body(get(room.commissioner(), base + keeper));
    assertThat(sheet.get("role").asText()).isEqualTo(keeperRule().roles().get(0));
    List<String> expectedFields = new ArrayList<>();
    pack.statSchema()
        .forEach(
            s -> {
              if (s.eventTypes().isEmpty()) {
                expectedFields.add(s.id() + "/");
              }
              s.eventTypes().forEach(t -> expectedFields.add(s.id() + "/" + t));
            });
    List<String> sheetFields = new ArrayList<>();
    for (JsonNode f : sheet.get("fields")) {
      sheetFields.add(f.get("stat").asText() + "/" + f.get("eventType").asText());
    }
    assertThat(sheetFields).containsExactlyElementsOf(expectedFields);

    // The keeper: one assist, the first save tier, one penalty goal, an appearance, a perfect
    // pass rate over the minimum volume. Every stat a rule reads gets a value; the saves feed both
    // the threshold rule and the role-only rule, each on its own stat.
    BigDecimal saves = threshold.tiers().get(0).atLeast();
    BigDecimal volume = accuracy.minVolume().atLeast();
    Map<String, BigDecimal> entered = new LinkedHashMap<>();
    entered.put(perUnit.stat(), BigDecimal.ONE);
    enter(entered, threshold.stat(), saves);
    enter(entered, keeperSaves.stat(), saves);
    enter(entered, pack.appearanceRule().stat(), pack.appearanceRule().atLeast());
    enter(entered, accuracy.minVolume().stat(), volume);
    enter(entered, accuracy.denominator(), volume);
    enter(entered, accuracy.numerator(), volume);
    List<Map<String, Object>> keeperSheet = new ArrayList<>();
    entered.forEach((stat, value) -> keeperSheet.add(field(stat, null, value)));
    keeperSheet.add(field(penalty.stat(), penalty.eventType(), 1));
    assertThat(
            put(room.commissioner(), base + keeper, Map.of("fields", keeperSheet)).getStatusCode())
        .isEqualTo(HttpStatus.OK);
    BigDecimal expectedKeeper =
        perUnit
            .points()
            .add(threshold.tiers().get(0).points())
            .add(keeperSaves.points().multiply(entered.get(keeperSaves.stat())))
            .add(penalty.points())
            .add(appearance.points())
            .add(bandPoints(accuracy, accuracy.scale()));

    // The outfield player: two assists and an appearance.
    var outfieldSheet =
        List.of(
            field(perUnit.stat(), null, 2),
            field(pack.appearanceRule().stat(), null, pack.appearanceRule().atLeast().intValue()));
    assertThat(
            put(room.commissioner(), base + outfield, Map.of("fields", outfieldSheet))
                .getStatusCode())
        .isEqualTo(HttpStatus.OK);
    BigDecimal expectedOutfield =
        perUnit.points().multiply(new BigDecimal(2)).add(appearance.points());
    assertThat(expectedKeeper).isGreaterThan(expectedOutfield);

    // A repeat recompute (of the room, and of the match) changes nothing.
    List<List<Object>> stored = storedPoints(roomId);
    assertThat(stored).hasSize(2);
    JsonNode standingsBefore =
        body(get(room.manager(0), "/api/rooms/" + roomId + "/scoring/standings"));
    scoring.recomputeRoom(roomId);
    scoring.recomputeRoom(roomId);
    scoring.recompute(roomId, "m1");
    assertThat(storedPoints(roomId)).isEqualTo(stored);
    JsonNode standings = body(get(room.manager(0), "/api/rooms/" + roomId + "/scoring/standings"));
    assertThat(standings).isEqualTo(standingsBefore);

    // Standings: the keeper's franchise leads on the keeper's total, the other on the outfielder's.
    assertThat(standings.get("matchesScored").asInt()).isEqualTo(1);
    JsonNode first = standings.get("rows").get(0);
    JsonNode second = standings.get("rows").get(1);
    assertThat(first.get("franchiseId").asText()).isEqualTo(room.franchise(0).toString());
    assertThat(first.get("rank").asInt()).isEqualTo(1);
    assertThat(first.get("total").decimalValue()).isEqualByComparingTo(expectedKeeper);
    assertThat(first.get("mine").asBoolean()).isTrue();
    assertThat(second.get("franchiseId").asText()).isEqualTo(room.franchise(1).toString());
    assertThat(second.get("rank").asInt()).isEqualTo(2);
    assertThat(second.get("total").decimalValue()).isEqualByComparingTo(expectedOutfield);

    // The match view: both franchises, one scorer each, and the caller's own player.
    String scoringBase = "/api/rooms/" + roomId + "/scoring";
    JsonNode results = body(get(room.manager(1), scoringBase + "/results"));
    assertThat(results.get(0).get("match").get("label").asText()).isEqualTo("Opener");
    assertThat(results.get(0).get("myPoints").decimalValue())
        .isEqualByComparingTo(expectedOutfield);
    JsonNode match = body(get(room.manager(1), scoringBase + "/results/m1"));
    assertThat(match.get("franchises")).hasSize(2);
    assertThat(match.get("franchises").get(0).get("franchiseId").asText())
        .isEqualTo(room.franchise(0).toString());
    assertThat(match.get("franchises").get(0).get("points").decimalValue())
        .isEqualByComparingTo(expectedKeeper);
    assertThat(match.get("franchises").get(0).get("scorers").asInt()).isEqualTo(1);
    assertThat(match.get("franchises").get(1).get("points").decimalValue())
        .isEqualByComparingTo(expectedOutfield);
    assertThat(match.get("mine")).hasSize(1);
    assertThat(match.get("mine").get(0).get("role").asText()).isEqualTo(roleOfLot(4));

    // The breakdown drills down to the rules of the pack, and its lines add up to the total.
    JsonNode breakdown = body(get(room.manager(0), scoringBase + "/results/m1/players/" + keeper));
    assertThat(breakdown.get("total").decimalValue()).isEqualByComparingTo(expectedKeeper);
    BigDecimal sum = BigDecimal.ZERO;
    List<String> ruleIds = new ArrayList<>();
    for (JsonNode line : breakdown.get("lines")) {
      sum = sum.add(line.get("points").decimalValue());
      ruleIds.add(line.get("ruleId").asText());
    }
    assertThat(sum).isEqualByComparingTo(expectedKeeper);
    assertThat(ruleIds)
        .containsExactlyInAnyOrder(
            perUnit.id(),
            threshold.id(),
            accuracy.id(),
            keeperRule().id(),
            penalty.id(),
            appearance.id());
    JsonNode other = body(get(room.manager(0), scoringBase + "/results/m1/players/" + outfield));
    assertThat(other.get("total").decimalValue()).isEqualByComparingTo(expectedOutfield);
    assertThat(other.get("lines").findValuesAsText("ruleId"))
        .containsExactlyInAnyOrder(perUnit.id(), appearance.id());
  }

  @Test
  void aWholeSeasonCycleRunsOnTheStubPackWithNoCoreChange() {
    Room room = roomFromThePack();
    runAuction(room);
    assertSummaryAndAuditLog(room);
    scoreAMatch(room);
  }
}
