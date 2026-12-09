package com.paddleup.scoring.service;

import com.paddleup.auction.service.SeasonStartedPort;
import com.paddleup.scoring.repository.PointsRepository;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * The scoring side of {@link SeasonStartedPort}: a room's season has started once it has points.
 */
@Service
class ScoredSeasonPort implements SeasonStartedPort {

  private final PointsRepository points;

  ScoredSeasonPort(PointsRepository points) {
    this.points = points;
  }

  @Override
  public boolean started(UUID roomId) {
    return points.anyForRoom(roomId);
  }
}
