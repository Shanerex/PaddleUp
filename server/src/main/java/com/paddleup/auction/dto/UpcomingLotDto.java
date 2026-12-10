package com.paddleup.auction.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * One lot still to be played, as the Up next sheet lists it. Role, tags and set are the room's pack
 * labels as frozen on the lot card; the base price is in the room's currency units. A re-opened lot
 * carries its own new lot number and {@code reopened} is true, so the sheet can say it comes back ahead
 * of its set.
 */
public record UpcomingLotDto(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int no,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String role,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String name,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<String> tags,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String set,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long basePrice,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean reopened) {}
