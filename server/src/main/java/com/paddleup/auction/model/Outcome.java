package com.paddleup.auction.model;

import java.time.Instant;

/**
 * The answer to an intent. {@code seq}, {@code amount} and {@code deadline} describe the accepted
 * event, and an accepted bid also carries the {@code nextBid} its broadcast carries; a rejection
 * carries only its {@code reason}.
 */
public record Outcome(
    boolean accepted,
    String reason,
    Long seq,
    int lot,
    Long amount,
    Instant deadline,
    Long nextBid) {

  public static Outcome rejected(int lot, String reason) {
    return new Outcome(false, reason, null, lot, null, null, null);
  }

  public static Outcome accepted(int lot, long seq, Long amount, Instant deadline, Long nextBid) {
    return new Outcome(true, null, seq, lot, amount, deadline, nextBid);
  }
}
