package com.paddleup.auction.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The retention window as the viewer may see it, all computed by the server. {@code mode} is {@code
 * fresh} or {@code continue}; {@code status} is {@code none}, {@code open} or {@code closed}.
 * {@code mine} is the viewer franchise's standing; {@code franchises} lists every franchise's, for
 * the Commissioner while the window is open and for everyone once it has closed. {@code players}
 * are the previous-squad cards the viewer may see (their own, or all for the Commissioner and after
 * close). {@code poolShort} is the Commissioner's warning that the pool left cannot fill every
 * squad.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record RetentionDto(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String mode,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String status,
    Instant closeAt,
    String costMode,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<RetentionPlayer> players,
    RetentionSummary mine,
    List<RetentionSummary> franchises,
    String poolShort) {

  /** A previous-squad player; {@code cost} is what keeping it costs (null when no price covers). */
  public record RetentionPlayer(
      @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID playerId,
      @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID franchiseId,
      @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String name,
      @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String country,
      @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String role,
      @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<String> tags,
      Long cost) {}

  public record RetentionTagUse(
      @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String tag,
      @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int used,
      @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int limit) {}

  /** One franchise: picks, used of the limit, per-tag use, cost, purse after and cards left. */
  public record RetentionSummary(
      @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID franchiseId,
      @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean hasPrevious,
      @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int maxRetentions,
      @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int used,
      @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<RetentionTagUse> tags,
      @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long cost,
      @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long purseAfter,
      @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int cards,
      @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<UUID> picks) {}
}
