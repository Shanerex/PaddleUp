package com.paddleup.scoring.dto;

import java.util.UUID;

/** The dataset player an unmapped provider player is mapped to. */
public record MapAlertRequest(UUID seasonPlayerId) {}
