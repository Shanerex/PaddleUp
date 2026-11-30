package com.paddleup.scoring.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * An ingestion run record. The counts are of matches by result and add up to the matches seen.
 * {@code matches} is filled on the detail read only.
 */
public record IngestionRunDto(
    UUID id,
    UUID datasetId,
    String trigger,
    UUID actor,
    UUID roomId,
    Instant startedAt,
    Instant endedAt,
    String outcome,
    String refusal,
    int providerCalls,
    int reusedFetches,
    int applied,
    int unchanged,
    int notCompleted,
    int failed,
    int notFetched,
    int refused,
    int held,
    List<String> notFetchedMatches,
    List<RunMatchResultDto> matches) {

  public IngestionRunDto {
    notFetchedMatches = notFetchedMatches == null ? List.of() : List.copyOf(notFetchedMatches);
  }
}
