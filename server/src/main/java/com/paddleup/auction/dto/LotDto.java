package com.paddleup.auction.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.paddleup.packs.dto.PickedStatsDto;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;

/** A lot's player card, frozen at go-live. {@code stats} is left out when the player has none. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record LotDto(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int no,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID playerId,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String name,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String country,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String role,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<String> tags,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String set,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int position,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long basePrice,
    @Schema(
            nullable = true,
            description =
                "Career stats in the one format the server chose, labelled by the room's pack."
                    + " Absent means no stats in any format: show the pack's empty-state line.")
        PickedStatsDto stats) {}
