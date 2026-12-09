package com.paddleup.auction.controller;

import com.paddleup.accounts.service.CurrentUser;
import com.paddleup.auction.dto.AuctionStateDto;
import com.paddleup.auction.dto.AuditDto;
import com.paddleup.auction.dto.BidRequest;
import com.paddleup.auction.dto.ControlRequest;
import com.paddleup.auction.dto.EventsDto;
import com.paddleup.auction.dto.FixRequest;
import com.paddleup.auction.dto.IntentResultDto;
import com.paddleup.auction.dto.PassRequest;
import com.paddleup.auction.dto.PicksRequest;
import com.paddleup.auction.dto.PresenceDto;
import com.paddleup.auction.dto.ReadyRequest;
import com.paddleup.auction.dto.RetentionRequest;
import com.paddleup.auction.dto.RtmRequest;
import com.paddleup.auction.dto.ScheduleRequest;
import com.paddleup.auction.dto.SummaryDto;
import com.paddleup.auction.dto.TicketDto;
import com.paddleup.auction.service.AuctionService;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The auction through REST. Bids and passes are intents: the client names a lot and an amount, and
 * the server decides. There is no cancel or undo route, because bids are irrevocable.
 */
@RestController
@RequestMapping("/api/rooms/{roomId}/auction")
class AuctionController {

  private final CurrentUser currentUser;
  private final AuctionService auction;

  AuctionController(CurrentUser currentUser, AuctionService auction) {
    this.currentUser = currentUser;
    this.auction = auction;
  }

  @PutMapping(value = "/schedule", consumes = MediaType.APPLICATION_JSON_VALUE)
  AuctionStateDto schedule(@PathVariable UUID roomId, @RequestBody ScheduleRequest request) {
    return auction.schedule(currentUser.require(), roomId, request);
  }

  @GetMapping
  AuctionStateDto state(@PathVariable UUID roomId) {
    return auction.state(currentUser.require(), roomId);
  }

  @GetMapping("/events")
  EventsDto events(
      @PathVariable UUID roomId,
      @RequestParam(defaultValue = "0") long after,
      @RequestParam(required = false) Integer limit) {
    return auction.events(currentUser.require(), roomId, after, limit);
  }

  @GetMapping("/audit")
  AuditDto audit(
      @PathVariable UUID roomId,
      @RequestParam(defaultValue = "all") String kind,
      @RequestParam(defaultValue = "0") long after,
      @RequestParam(required = false) Integer limit) {
    return auction.audit(currentUser.require(), roomId, kind, after, limit);
  }

  @GetMapping("/summary")
  SummaryDto summary(@PathVariable UUID roomId) {
    return auction.summary(currentUser.require(), roomId);
  }

  @PostMapping(value = "/summary/assignments", consumes = MediaType.APPLICATION_JSON_VALUE)
  IntentResultDto assign(@PathVariable UUID roomId, @RequestBody FixRequest request) {
    return auction.assign(currentUser.require(), roomId, request);
  }

  @PostMapping(value = "/summary/waivers", consumes = MediaType.APPLICATION_JSON_VALUE)
  IntentResultDto waive(@PathVariable UUID roomId, @RequestBody FixRequest request) {
    return auction.waive(currentUser.require(), roomId, request);
  }

  @PostMapping(value = "/bids", consumes = MediaType.APPLICATION_JSON_VALUE)
  IntentResultDto bid(@PathVariable UUID roomId, @RequestBody BidRequest request) {
    return auction.bid(currentUser.require(), roomId, request);
  }

  @PostMapping(value = "/passes", consumes = MediaType.APPLICATION_JSON_VALUE)
  IntentResultDto pass(@PathVariable UUID roomId, @RequestBody PassRequest request) {
    return auction.pass(currentUser.require(), roomId, request);
  }

  @PostMapping(value = "/controls", consumes = MediaType.APPLICATION_JSON_VALUE)
  IntentResultDto control(@PathVariable UUID roomId, @RequestBody ControlRequest request) {
    return auction.control(currentUser.require(), roomId, request);
  }

  @PutMapping(value = "/picks", consumes = MediaType.APPLICATION_JSON_VALUE)
  IntentResultDto picks(@PathVariable UUID roomId, @RequestBody PicksRequest request) {
    return auction.picks(currentUser.require(), roomId, request);
  }

  @PutMapping(value = "/retention", consumes = MediaType.APPLICATION_JSON_VALUE)
  IntentResultDto retention(@PathVariable UUID roomId, @RequestBody RetentionRequest request) {
    return auction.retention(currentUser.require(), roomId, request);
  }

  @PostMapping(value = "/rtm", consumes = MediaType.APPLICATION_JSON_VALUE)
  IntentResultDto rtm(@PathVariable UUID roomId, @RequestBody RtmRequest request) {
    return auction.rtm(currentUser.require(), roomId, request);
  }

  @PutMapping(value = "/ready", consumes = MediaType.APPLICATION_JSON_VALUE)
  PresenceDto ready(@PathVariable UUID roomId, @RequestBody ReadyRequest request) {
    return auction.ready(currentUser.require(), roomId, request);
  }

  @PostMapping("/ticket")
  TicketDto ticket(@PathVariable UUID roomId) {
    return auction.ticket(currentUser.require(), roomId);
  }
}
