package com.paddleup.boundaryfixture;

import com.paddleup.accounts.dto.UserId;
import com.paddleup.auction.service.AuctionService;
import java.util.UUID;

/** Test fixture for AdvisorBoundaryTest: calls AuctionService#state and drops the result. */
class LeakyCall {
  void peek(AuctionService auction, UserId caller, UUID room) {
    auction.state(caller, room);
  }
}
