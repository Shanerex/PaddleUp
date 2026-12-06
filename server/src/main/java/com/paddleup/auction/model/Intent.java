package com.paddleup.auction.model;

import java.util.UUID;

/**
 * What a franchise asks for. {@code franchiseId} is null when the caller owns no franchise; {@code
 * amount} is used by bids only.
 */
public record Intent(Kind kind, UUID intentId, UUID actor, UUID franchiseId, int lot, long amount) {

  public enum Kind {
    BID,
    PASS,
    RTM_INVOKE,
    RTM_PASS,
    RTM_RAISE,
    RTM_HOLD,
    RTM_MATCH,
    RTM_DECLINE;

    /** True for the right-to-match decisions. */
    public boolean rtm() {
      return name().startsWith("RTM_");
    }

    /** The right-to-match kind for a wire action such as {@code invoke}, if there is one. */
    public static java.util.Optional<Kind> fromRtmAction(String action) {
      return action == null
          ? java.util.Optional.empty()
          : java.util.Arrays.stream(values())
              .filter(k -> k.rtm() && k.name().substring(4).equalsIgnoreCase(action))
              .findFirst();
    }
  }

  public static Intent rtm(
      Kind kind, UUID intentId, UUID actor, UUID franchiseId, int lot, long amount) {
    return new Intent(kind, intentId, actor, franchiseId, lot, amount);
  }

  public static Intent bid(UUID intentId, UUID actor, UUID franchiseId, int lot, long amount) {
    return new Intent(Kind.BID, intentId, actor, franchiseId, lot, amount);
  }

  public static Intent pass(UUID intentId, UUID actor, UUID franchiseId, int lot) {
    return new Intent(Kind.PASS, intentId, actor, franchiseId, lot, 0);
  }
}
