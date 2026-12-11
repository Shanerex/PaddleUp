package com.paddleup.boundaryfixture;

import com.paddleup.auction.dto.UpcomingLotDto;
import java.util.List;

/** Test fixture for AdvisorBoundaryTest: reads the upcoming rows. */
class LeakyUpcoming {
  int count(List<UpcomingLotDto> rows) {
    return rows.size();
  }
}
