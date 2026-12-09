package com.paddleup.rooms.controller;

import com.paddleup.accounts.service.CurrentUser;
import com.paddleup.rooms.dto.PreviousSquadRequest;
import com.paddleup.rooms.dto.PreviousSquadsDto;
import com.paddleup.rooms.service.PreviousSquadService;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Previous squads: the Commissioner reads and sets them until the auction is scheduled. */
@RestController
@RequestMapping("/api/rooms/{id}/previous-squads")
class PreviousSquadController {

  private final CurrentUser currentUser;
  private final PreviousSquadService squads;

  PreviousSquadController(CurrentUser currentUser, PreviousSquadService squads) {
    this.currentUser = currentUser;
    this.squads = squads;
  }

  @GetMapping
  PreviousSquadsDto list(@PathVariable UUID id) {
    return squads.list(currentUser.require(), id);
  }

  @PutMapping(value = "/{franchiseId}", consumes = MediaType.APPLICATION_JSON_VALUE)
  PreviousSquadsDto save(
      @PathVariable UUID id,
      @PathVariable UUID franchiseId,
      @RequestBody PreviousSquadRequest request) {
    return squads.save(currentUser.require(), id, franchiseId, request);
  }
}
