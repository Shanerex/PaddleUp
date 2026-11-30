package com.paddleup.scoring.dto;

/** A Commissioner's request to ingest one match of the room's dataset. */
public record TriggerRunRequest(String matchId) {}
