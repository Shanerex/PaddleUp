package com.paddleup.scoring.controller;

import com.paddleup.accounts.dto.UserId;
import com.paddleup.accounts.service.CurrentUser;
import com.paddleup.scoring.dto.AdminTriggerRequest;
import com.paddleup.scoring.dto.IngestionAlertDto;
import com.paddleup.scoring.dto.IngestionRunDto;
import com.paddleup.scoring.dto.MapAlertRequest;
import com.paddleup.scoring.exception.InvalidRequestException;
import com.paddleup.scoring.service.AlertService;
import com.paddleup.scoring.service.IngestionService;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Ingestion for app admins: trigger a run for any dataset, read run records, and resolve alerts.
 * Every route is 403 unless the caller is on the admin list, so a room member cannot read runs.
 */
@RestController
@RequestMapping("/api/admin/ingestion")
class IngestionAdminController {

  private final CurrentUser currentUser;
  private final IngestionService ingestion;
  private final AlertService alerts;

  IngestionAdminController(
      CurrentUser currentUser, IngestionService ingestion, AlertService alerts) {
    this.currentUser = currentUser;
    this.ingestion = ingestion;
    this.alerts = alerts;
  }

  private UserId admin() {
    UserId user = currentUser.require();
    ingestion.requireAdmin(user);
    return user;
  }

  @PostMapping(value = "/runs", consumes = MediaType.APPLICATION_JSON_VALUE)
  @ResponseStatus(HttpStatus.ACCEPTED)
  IngestionRunDto trigger(@RequestBody AdminTriggerRequest request) {
    UserId user = admin();
    if (request == null) {
      throw new InvalidRequestException("A dataset id is needed");
    }
    return ingestion.triggerAdmin(user, request.datasetId(), request.matchIds());
  }

  @GetMapping("/runs")
  List<IngestionRunDto> runs(@RequestParam(defaultValue = "50") int limit) {
    admin();
    return ingestion.runs(limit);
  }

  @GetMapping("/runs/{id}")
  IngestionRunDto run(@PathVariable UUID id) {
    admin();
    return ingestion.run(id);
  }

  @GetMapping("/alerts")
  List<IngestionAlertDto> alerts(@RequestParam(required = false) String status) {
    admin();
    return alerts.list(status);
  }

  @PostMapping(value = "/alerts/{id}/map", consumes = MediaType.APPLICATION_JSON_VALUE)
  IngestionAlertDto map(@PathVariable UUID id, @RequestBody MapAlertRequest request) {
    UserId user = admin();
    return alerts.map(user, id, request.seasonPlayerId());
  }

  @PostMapping("/alerts/{id}/dismiss")
  IngestionAlertDto dismiss(@PathVariable UUID id) {
    UserId user = admin();
    return alerts.dismiss(user, id);
  }
}
