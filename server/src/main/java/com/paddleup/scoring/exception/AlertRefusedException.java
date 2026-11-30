package com.paddleup.scoring.exception;

/**
 * An alert action was refused: the alert does not exist ({@code unknown_alert}, 404), is not open
 * any more ({@code alert_resolved}, 409), cannot be mapped ({@code not_mappable}, 409) or names a
 * player outside its dataset ({@code unknown_player}, 404).
 */
public class AlertRefusedException extends RuntimeException {

  private final String code;
  private final boolean conflict;

  private AlertRefusedException(String code, String message, boolean conflict) {
    super(message);
    this.code = code;
    this.conflict = conflict;
  }

  public static AlertRefusedException unknownAlert() {
    return new AlertRefusedException("unknown_alert", "No such alert", false);
  }

  public static AlertRefusedException resolved() {
    return new AlertRefusedException("alert_resolved", "This alert is already resolved", true);
  }

  public static AlertRefusedException notMappable() {
    return new AlertRefusedException(
        "not_mappable", "Only an unmapped-player alert can be mapped", true);
  }

  public static AlertRefusedException unknownPlayer() {
    return new AlertRefusedException("unknown_player", "That player is not in the dataset", false);
  }

  public String code() {
    return code;
  }

  /** True for 409, false for 404. */
  public boolean conflict() {
    return conflict;
  }
}
