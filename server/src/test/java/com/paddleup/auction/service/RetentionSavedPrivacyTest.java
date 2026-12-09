package com.paddleup.auction.service;

import static com.paddleup.auction.service.AuctionFixtures.A;
import static com.paddleup.auction.service.AuctionFixtures.B;
import static com.paddleup.auction.service.AuctionFixtures.ROOM;
import static com.paddleup.auction.service.AuctionFixtures.T0;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.paddleup.auction.dto.AuctionEventDto;
import com.paddleup.auction.model.AuctionEvent;
import com.paddleup.auction.model.AuctionState;
import com.paddleup.auction.model.Events;
import com.paddleup.auction.model.RetentionWindow;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.messaging.simp.SimpMessageSendingOperations;

/**
 * CR3-2: while the retention window is open, who has saved picks (so who has a previous squad) goes
 * to the franchise itself and the Commissioner only, in the broadcast, the replay and the audit.
 */
class RetentionSavedPrivacyTest {

  private static final AuctionEvent SAVED =
      Events.retentionSaved(
          3, T0, A, UUID.randomUUID(), UUID.randomUUID(), List.of(UUID.randomUUID()));

  private static AuctionState state(boolean open) {
    AuctionState s = AuctionFixtures.lotOneOpen();
    AuctionState.Builder b = s.edit();
    RetentionWindow window = RetentionWindow.opened(T0, null);
    b.retention = open ? window : window.closed(Map.of(), Map.of(), Map.of());
    return b.build();
  }

  @Test
  void anOpenWindowHidesTheFranchiseFromOtherManagersAndKeepsItForTheOwnerAndTheCommissioner() {
    var other = AuctionViews.event(SAVED, state(true), null, B, false);
    var own = AuctionViews.event(SAVED, state(true), null, A, false);
    var commissioner = AuctionViews.event(SAVED, state(true), null, null, true);
    var outsider = AuctionViews.event(SAVED, state(true), null, null, false);

    assertThat(other.franchiseId()).isNull();
    assertThat(outsider.franchiseId()).isNull();
    assertThat(own.franchiseId()).isEqualTo(A);
    assertThat(own.payload()).containsKey("players");
    assertThat(commissioner.franchiseId()).isEqualTo(A);
    assertThat(other.kind()).isEqualTo("retention_saved");
  }

  @Test
  void onceTheWindowIsClosedTheFranchiseShowsAgain() {
    assertThat(AuctionViews.event(SAVED, state(false), null, B, false).franchiseId()).isEqualTo(A);
  }

  @Test
  void theBroadcastToTheWholeRoomNeverNamesTheFranchiseWhileTheWindowIsOpen() {
    SimpMessageSendingOperations out = mock(SimpMessageSendingOperations.class);
    @SuppressWarnings("unchecked")
    ObjectProvider<SimpMessageSendingOperations> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenReturn(out);
    var broadcaster = new AuctionBroadcaster(provider, Clock.fixed(T0, ZoneOffset.UTC));

    broadcaster.events(ROOM, List.of(SAVED), state(true));

    ArgumentCaptor<Object> sent = ArgumentCaptor.forClass(Object.class);
    verify(out).convertAndSend(eq("/topic/auctions/" + ROOM), sent.capture());
    var dto = (AuctionEventDto) sent.getValue();
    assertThat(dto.kind()).isEqualTo("retention_saved");
    assertThat(dto.franchiseId()).isNull();
    assertThat(dto.payload()).isEmpty();
    assertThat(dto.toString()).doesNotContain(A.toString());
  }

  @Test
  void theAuditRowFollowsTheSameRule() {
    var other = AuditViews.entry(SAVED, state(true), B, false);
    var own = AuditViews.entry(SAVED, state(true), A, false);
    var commissioner = AuditViews.entry(SAVED, state(true), null, true);

    assertThat(other.franchiseId()).isNull();
    assertThat(other.detail()).doesNotContainKey("players");
    assertThat(own.franchiseId()).isEqualTo(A);
    assertThat(commissioner.franchiseId()).isEqualTo(A);
    assertThat(AuditViews.entry(SAVED, state(false), B, false).franchiseId()).isEqualTo(A);
  }
}
