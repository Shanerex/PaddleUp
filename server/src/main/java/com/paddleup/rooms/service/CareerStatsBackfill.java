package com.paddleup.rooms.service;

import com.paddleup.packs.dto.CareerStatsBlockDto;
import com.paddleup.packs.exception.PackNotFoundException;
import com.paddleup.packs.service.PackService;
import com.paddleup.rooms.repository.RoomRepository;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Rooms made before the career-stats vocabulary was snapshotted, or before it gained a part the
 * card needs, get their pack's block written into their snapshot once, at startup, while they are
 * not yet live. Their lots then carry stats at go-live. A live or finished room is left alone: its
 * lots are already frozen. A pack without the block, or one no longer loaded, writes nothing.
 */
@Component
public class CareerStatsBackfill {

  private static final Logger log = LoggerFactory.getLogger(CareerStatsBackfill.class);

  private final RoomRepository rooms;
  private final PackService packs;

  CareerStatsBackfill(RoomRepository rooms, PackService packs) {
    this.rooms = rooms;
    this.packs = packs;
  }

  /** Backfills every room still missing the block; returns how many were written. */
  @EventListener(ApplicationReadyEvent.class)
  public int backfillMissing() {
    int written = 0;
    for (Map.Entry<UUID, String> room : rooms.withoutCareerStats()) {
      CareerStatsBlockDto block;
      try {
        block = packs.get(room.getValue()).careerStats();
      } catch (PackNotFoundException e) {
        log.warn("Room {} has no career stats and its pack is not loaded", room.getKey());
        continue;
      }
      if (block != null && block.complete() && rooms.setCareerStats(room.getKey(), block)) {
        written++;
      }
    }
    if (written > 0) {
      log.info("Wrote the pack career stats into {} room snapshots", written);
    }
    return written;
  }
}
