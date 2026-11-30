package com.paddleup.scoring.dto;

/** What a run did with one match: its result, the rows held unscored, and whether it was reused. */
public record RunMatchResultDto(String matchId, String result, int held, boolean reused) {}
