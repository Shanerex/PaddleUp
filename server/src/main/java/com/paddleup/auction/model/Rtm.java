package com.paddleup.auction.model;

import java.util.UUID;

/**
 * The right-to-match offer on the open lot. {@code step} is {@code offer} (the previous franchise
 * invokes or passes), {@code raise} (the winner raises or holds) or {@code match} (the previous
 * franchise matches or declines). The winner and the standing amount are the lot's leader and
 * current bid; the step's deadline is the state's deadline, so pause and restart treat it as they
 * treat a bid timer. {@code offered} is the winning amount the offer was made at, before any raise.
 */
public record Rtm(String step, UUID rtmFranchise, long offered) {

  public static final String OFFER = "offer";
  public static final String RAISE = "raise";
  public static final String MATCH = "match";
}
