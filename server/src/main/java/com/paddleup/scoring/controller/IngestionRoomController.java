package com.paddleup.scoring.controller;

import com.paddleup.accounts.service.CurrentUser;
import com.paddleup.scoring.dto.IngestionRunDto;
import com.paddleup.scoring.dto.TriggerRunRequest;
import com.paddleup.scoring.exception.InvalidRequestException;
import com.paddleup.scoring.service.IngestionService;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Commissioner's on-demand ingestion of one match of the room's dataset. A member who is not
 * the Commissioner gets 403, a non-member 404 and a signed-out caller 401; an app admin may also
 * trigger. The run is accepted (202) and executes in the background.
 */
@RestController
@RequestMapping("/api/rooms/{roomId}/ingestion")
class IngestionRoomController {

  private final CurrentUser currentUser;
  private final IngestionService ingestion;

  IngestionRoomController(CurrentUser currentUser, IngestionService ingestion) {
    this.currentUser = currentUser;
    this.ingestion = ingestion;
  }

  @PostMapping(value = "/runs", consumes = MediaType.APPLICATION_JSON_VALUE)
  @ResponseStatus(HttpStatus.ACCEPTED)
  IngestionRunDto trigger(@PathVariable UUID roomId, @RequestBody TriggerRunRequest request) {
    if (request == null || request.matchId() == null) {
      throw new InvalidRequestException("A match id is needed");
    }
    return ingestion.triggerForRoom(currentUser.require(), roomId, request.matchId());
  }
}
