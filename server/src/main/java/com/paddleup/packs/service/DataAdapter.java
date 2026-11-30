package com.paddleup.packs.service;

import com.paddleup.packs.dto.FixtureDto;
import com.paddleup.packs.dto.StatSheetDto;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * A source of fixtures and completed-match stats for a pack. Implement it as a Spring bean; a pack
 * selects it by setting its {@code adapterKey} equal to {@link #key()}. Keys must be unique.
 *
 * <p>Contract: {@link #listFixtures} and {@link #fetchStats} each make exactly one provider call
 * (so the caller can count calls against a quota) and throw {@link
 * com.paddleup.packs.exception.AdapterCallException} when it fails; {@link #mapPlayerId} makes no
 * provider call at all (a pure lookup the caller may repeat per stat line, uncounted). A stat the
 * provider cannot supply is omitted from the line, never filled with 0, so manual entry can fill
 * it. Provider code lives only in a module-private {@code packs.adapter.<key>} package.
 */
public interface DataAdapter {

  /** The key packs use to select this adapter. */
  String key();

  /**
   * Whether the adapter can make calls now, for example whether its provider key is configured. The
   * caller checks it before it spends any quota on a call, and reports an unavailable adapter as
   * "no provider". Makes no provider call. An adapter with nothing to configure keeps the default.
   */
  default boolean available() {
    return true;
  }

  /** Fixtures starting within the window. */
  List<FixtureDto> listFixtures(Instant from, Instant to);

  /**
   * Stats of a match, in the pack's stat schema; {@link StatSheetDto#completed()} is false while
   * the match is not finished.
   */
  StatSheetDto fetchStats(String externalMatchId);

  /**
   * The canonical provider player id for an external one, when known; it is the value a dataset
   * player holds as its provider id. Makes no provider call and no I/O: the caller invokes it for
   * every stat line of a sheet and does not budget it.
   */
  Optional<String> mapPlayerId(String externalPlayerId);
}
