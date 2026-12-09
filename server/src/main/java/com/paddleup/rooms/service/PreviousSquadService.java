package com.paddleup.rooms.service;

import com.paddleup.accounts.dto.UserId;
import com.paddleup.packs.dto.PresetDto;
import com.paddleup.rooms.dto.PreviousSquadRequest;
import com.paddleup.rooms.dto.PreviousSquadsDto;
import com.paddleup.rooms.dto.RoomState;
import com.paddleup.rooms.exception.RoomConflictException;
import com.paddleup.rooms.exception.RoomNotFoundException;
import com.paddleup.rooms.exception.RoomsRequestException;
import com.paddleup.rooms.model.Franchise;
import com.paddleup.rooms.model.LogKind;
import com.paddleup.rooms.model.PoolPlayer;
import com.paddleup.rooms.model.Room;
import com.paddleup.rooms.repository.FranchiseRepository;
import com.paddleup.rooms.repository.PreviousSquadRepository;
import com.paddleup.rooms.repository.RoomLogRepository;
import com.paddleup.rooms.repository.RoomPoolRepository;
import com.paddleup.rooms.repository.RoomRepository;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The Commissioner's previous squads (FR-30): which pool players each current franchise held last
 * season, and what retaining each costs when costs are set by hand (FR-31). Open only until the
 * auction is scheduled, and every save is a room log entry written in the same transaction.
 */
@Service
public class PreviousSquadService {

  /** Most players one franchise's previous squad may hold. */
  public static final int SQUAD_MAX = 60;

  /** Largest custom cost, in the smallest currency unit. */
  public static final long COST_MAX = 1_000_000_000_000L;

  private final MembershipGuard guard;
  private final FranchiseRepository franchises;
  private final RoomPoolRepository pools;
  private final PreviousSquadRepository squads;
  private final RoomLogRepository log;
  private final RoomRepository rooms;
  private final Clock clock;

  PreviousSquadService(
      MembershipGuard guard,
      FranchiseRepository franchises,
      RoomPoolRepository pools,
      PreviousSquadRepository squads,
      RoomLogRepository log,
      RoomRepository rooms,
      Clock clock) {
    this.guard = guard;
    this.franchises = franchises;
    this.pools = pools;
    this.squads = squads;
    this.log = log;
    this.rooms = rooms;
    this.clock = clock;
  }

  /** True while previous squads and retention settings may still change. */
  static boolean open(RoomState state) {
    return state == RoomState.SETUP || state == RoomState.RETENTION;
  }

  /** Every franchise's previous squad, for the Commissioner. */
  @Transactional(readOnly = true)
  public PreviousSquadsDto list(UserId caller, UUID roomId) {
    var access = guard.member(roomId, caller);
    if (!access.commissioner()) {
      throw new com.paddleup.rooms.exception.RoomForbiddenException(
          "Only the Commissioner can do this");
    }
    Room room = access.room();
    Map<UUID, PoolPlayer> players = new LinkedHashMap<>();
    pools.players(roomId).forEach(p -> players.put(p.id(), p));
    Map<UUID, List<PreviousSquadRepository.Row>> rows = squads.grouped(roomId);
    List<PreviousSquadsDto.FranchiseSquad> out = new ArrayList<>();
    for (Franchise f : franchises.findByRoom(roomId)) {
      List<PreviousSquadsDto.PreviousPlayer> list = new ArrayList<>();
      for (var row : rows.getOrDefault(f.id(), List.of())) {
        PoolPlayer p = players.get(row.playerId());
        if (p != null) {
          list.add(
              new PreviousSquadsDto.PreviousPlayer(
                  p.id(),
                  p.name(),
                  p.country(),
                  p.role(),
                  List.copyOf(p.tags()),
                  p.basePrice(),
                  row.customCost()));
        }
      }
      out.add(new PreviousSquadsDto.FranchiseSquad(f.id(), list));
    }
    return new PreviousSquadsDto(costMode(room), open(room.state()), out);
  }

  /**
   * Replaces one franchise's previous squad. Before the auction is scheduled, Commissioner only.
   */
  @Transactional
  public PreviousSquadsDto save(
      UserId caller, UUID roomId, UUID franchiseId, PreviousSquadRequest request) {
    guard.commissioner(roomId, caller);
    // The row lock makes a save and the Continue schedule that reads the squads take turns.
    Room room = rooms.findForUpdate(roomId).orElseThrow(RoomNotFoundException::new);
    if (!open(room.state())) {
      throw new RoomConflictException(
          RoomConflictException.ROOM_LOCKED,
          "Previous squads are locked once the auction is scheduled");
    }
    if (request == null || request.players() == null) {
      throw new RoomsRequestException("players", "Players are required");
    }
    Franchise franchise =
        franchises
            .findById(franchiseId)
            .filter(f -> f.roomId().equals(roomId))
            .orElseThrow(
                () ->
                    new RoomsRequestException("franchiseId", "That franchise is not in this room"));
    if (request.players().size() > SQUAD_MAX) {
      throw new RoomsRequestException(
          "players", "A previous squad holds at most " + SQUAD_MAX + " players");
    }
    boolean custom = PresetDto.Retention.CUSTOM.equals(costMode(room));
    Set<UUID> seen = new HashSet<>();
    for (var member : request.players()) {
      if (member == null || member.playerId() == null) {
        throw new RoomsRequestException("players", "Every entry needs a player");
      }
      if (!seen.add(member.playerId())) {
        throw new RoomsRequestException("players", "A player can be listed only once");
      }
      if (pools.player(roomId, member.playerId()).isEmpty()) {
        throw new RoomsRequestException("players", "A player is not in this room's pool");
      }
      var holder = squads.holder(roomId, member.playerId());
      if (holder.isPresent() && !holder.get().equals(franchiseId)) {
        throw new RoomConflictException(
            RoomConflictException.DUPLICATE,
            "A player is already in another franchise's previous squad");
      }
      // A cost may stay unset while the Commissioner fills the squad in; a Continue schedule
      // refuses any unset custom cost (no_cost), so none reaches a retention window.
      if (custom
          && member.customCost() != null
          && (member.customCost() < 0 || member.customCost() > COST_MAX)) {
        throw new RoomsRequestException(
            "players", "A custom cost must be between 0 and " + COST_MAX);
      }
    }
    squads.deleteFranchise(roomId, franchiseId);
    int position = 0;
    for (var member : request.players()) {
      squads.insert(
          roomId, franchiseId, member.playerId(), custom ? member.customCost() : null, position++);
    }
    log.append(
        roomId,
        LogKind.RETENTION_SQUAD_SAVED,
        caller.value(),
        Map.of(
            "franchiseId",
            franchise.id().toString(),
            "players",
            request.players().stream().map(m -> m.playerId().toString()).toList(),
            "costMode",
            costMode(room)),
        clock.instant());
    return list(caller, roomId);
  }

  static String costMode(Room room) {
    return costMode(room.config());
  }

  static String costMode(com.paddleup.rooms.dto.RoomConfigDto config) {
    var retention = config.retention();
    return retention != null && retention.customCosts()
        ? PresetDto.Retention.CUSTOM
        : PresetDto.Retention.SLAB;
  }
}
