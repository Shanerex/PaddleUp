package com.paddleup.auction.model;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * What the Commissioner asks for after the auction has ended, to clear one franchise's flag: assign
 * an unsold lot at base price ({@code lot}), or waive its minimum with a {@code reason}. Whether
 * the caller is the Commissioner is checked before this reaches the runner.
 */
public record Fix(
    Action action, UUID intentId, UUID actor, UUID franchiseId, int lot, String reason) {

  public enum Action {
    ASSIGN,
    WAIVE;

    public String value() {
      return name().toLowerCase(Locale.ROOT);
    }

    public static Optional<Action> fromValue(String value) {
      return Arrays.stream(values()).filter(a -> a.value().equals(value)).findFirst();
    }
  }
}
