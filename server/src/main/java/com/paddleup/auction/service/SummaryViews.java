package com.paddleup.auction.service;

import com.paddleup.auction.dto.FixOptionDto;
import com.paddleup.auction.dto.RoleNeedDto;
import com.paddleup.auction.dto.SummaryDto;
import com.paddleup.auction.dto.SummaryFranchiseDto;
import com.paddleup.auction.model.AuctionState;
import com.paddleup.auction.model.Lot;
import com.paddleup.auction.model.SquadEntry;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Turns an ended auction's state into the summary dto. */
final class SummaryViews {

  static final String NONE = "none";
  static final String OPEN = "open";
  static final String WAIVED = "waived";

  private SummaryViews() {}

  static SummaryDto summary(AuctionState s, boolean fixable) {
    List<SummaryFranchiseDto> franchises = new ArrayList<>();
    int sold = 0;
    int open = 0;
    for (UUID franchise : s.purses().keySet()) {
      SummaryFranchiseDto row = franchise(s, franchise);
      sold += row.squad();
      if (OPEN.equals(row.flag())) {
        open++;
      }
      franchises.add(row);
    }
    int lots = (int) s.lots().stream().map(Lot::playerId).distinct().count();
    return new SummaryDto(
        s.endedAt(), lots, sold, s.unsold().size(), open, fixable, franchises);
  }

  private static SummaryFranchiseDto franchise(AuctionState s, UUID franchise) {
    List<SquadEntry> squad = s.squads().getOrDefault(franchise, List.of());
    long spent = squad.stream().mapToLong(SquadEntry::price).sum();
    SummaryRules.Gaps gaps = SummaryRules.gaps(s, franchise);
    String waived = s.waivers().get(franchise);
    String flag = gaps.empty() ? NONE : waived != null ? WAIVED : OPEN;
    List<FixOptionDto> fixes = new ArrayList<>();
    if (OPEN.equals(flag)) {
      for (int no : s.unsold()) {
        Lot lot = s.lots().get(no - 1);
        if (SummaryRules.fills(s, franchise, lot)) {
          fixes.add(
              new FixOptionDto(AuctionViews.lot(lot), SummaryRules.blocked(s, franchise, lot)));
        }
      }
    }
    return new SummaryFranchiseDto(
        franchise,
        squad.size(),
        spent,
        s.purses().getOrDefault(franchise, 0L),
        flag,
        WAIVED.equals(flag) ? waived : null,
        gaps.squadShort(),
        gaps.roles().stream().map(n -> new RoleNeedDto(n.role(), n.have(), n.min())).toList(),
        fixes);
  }
}
