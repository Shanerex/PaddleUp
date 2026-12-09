package com.paddleup.auction.service;

import java.util.UUID;

/**
 * Tells the auction whether a room's season has scored anything yet. The scoring module implements
 * it, so the auction never reaches into scoring; it closes the summary fixes once points exist.
 */
public interface SeasonStartedPort {

  /** True once any match of the room has stored points. */
  boolean started(UUID roomId);
}
