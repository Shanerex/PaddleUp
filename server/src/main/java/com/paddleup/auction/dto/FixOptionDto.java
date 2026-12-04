package com.paddleup.auction.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * An unsold player who fills a flagged franchise's gap, at his base price. {@code blocked} says why
 * the franchise cannot take him ({@code purse}, {@code squad_full} or {@code quota}); null when it
 * can.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record FixOptionDto(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) LotDto player, String blocked) {}
