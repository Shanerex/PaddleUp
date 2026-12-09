package com.paddleup.auction.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;

/**
 * One franchise on the auction summary. {@code flag} is {@code none} (every minimum met), {@code
 * open} (a minimum is unmet and unresolved) or {@code waived} (unmet, and the Commissioner gave a
 * {@code waivedReason}). {@code squadShort} is how many players it lacks for the squad minimum (0
 * when it has enough), {@code roleNeeds} the role minimums it misses. {@code fixes} lists, for an
 * open flag only, the unsold players who fill the gap.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SummaryFranchiseDto(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID franchiseId,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int squad,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long spent,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long purse,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String flag,
    String waivedReason,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int squadShort,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<RoleNeedDto> roleNeeds,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<FixOptionDto> fixes) {}
