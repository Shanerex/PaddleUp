package com.paddleup.scoring.service;

import com.paddleup.scoring.dto.ProviderStatLineDto;
import java.util.List;
import java.util.UUID;

/** Test door to the package-private provider write, for tests outside the service package. */
public final class ProviderStatsFixture {

  private ProviderStatsFixture() {}

  public static void put(
      MatchStatsService service, UUID datasetId, String matchId, List<ProviderStatLineDto> lines) {
    service.putProviderStats(datasetId, matchId, lines);
  }
}
