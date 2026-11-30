package com.paddleup.scoring.service;

import com.paddleup.accounts.dto.UserId;
import com.paddleup.packs.service.SeasonDatasetService;
import com.paddleup.scoring.dto.IngestionAlertDto;
import com.paddleup.scoring.exception.AlertRefusedException;
import com.paddleup.scoring.exception.InvalidRequestException;
import com.paddleup.scoring.model.IngestAlert;
import com.paddleup.scoring.repository.IngestAlertRepository;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Admin resolution of ingestion alerts. Mapping stores the admin's choice of dataset player for a
 * provider player, scores that player's held rows (keeping every other stored value) and marks the
 * alert mapped, all in one transaction; a match that a run is applying at the time waits on the
 * match lock. Dismissing marks the alert dismissed and leaves its rows held and unscored. The
 * caller has already checked that the user is an app admin.
 */
@Service
public class AlertService {

  private static final int LIST_MAX = 200;

  private final IngestAlertRepository alerts;
  private final MatchApplier applier;
  private final SeasonDatasetService seasons;
  private final Clock clock;

  AlertService(
      IngestAlertRepository alerts,
      MatchApplier applier,
      SeasonDatasetService seasons,
      Clock clock) {
    this.alerts = alerts;
    this.applier = applier;
    this.seasons = seasons;
    this.clock = clock;
  }

  /** Alerts with this status (open, mapped or dismissed), or all when it is null. */
  @Transactional(readOnly = true)
  public List<IngestionAlertDto> list(String status) {
    IngestAlert.Status wanted = null;
    if (status != null && !status.isBlank()) {
      try {
        wanted = IngestAlert.Status.of(status);
      } catch (IllegalArgumentException e) {
        throw new InvalidRequestException("Unknown alert status");
      }
    }
    return alerts.list(wanted, LIST_MAX).stream().map(AlertService::toDto).toList();
  }

  @Transactional
  public IngestionAlertDto map(UserId admin, UUID alertId, UUID seasonPlayerId) {
    if (seasonPlayerId == null) {
      throw new InvalidRequestException("A player id is needed");
    }
    // Row lock first: a concurrent map or dismiss of this alert waits, then is refused as resolved.
    IngestAlert alert =
        alerts.findForUpdate(alertId).orElseThrow(AlertRefusedException::unknownAlert);
    if (alert.kind() != IngestAlert.Kind.UNMAPPED) {
      throw AlertRefusedException.notMappable();
    }
    if (alert.status() != IngestAlert.Status.OPEN) {
      throw AlertRefusedException.resolved();
    }
    if (seasons.player(alert.datasetId(), seasonPlayerId).isEmpty()) {
      throw AlertRefusedException.unknownPlayer();
    }
    alerts.upsertMap(
        alert.datasetId(),
        alert.providerPlayerId(),
        seasonPlayerId,
        admin.value(),
        clock.instant());
    applier.applyMapped(alert.datasetId(), alert.providerPlayerId(), seasonPlayerId);
    if (!alerts.resolve(alertId, IngestAlert.Status.MAPPED, admin.value(), clock.instant())) {
      // Not open any more although it was locked open above: roll the whole map back.
      throw AlertRefusedException.resolved();
    }
    return toDto(alerts.find(alertId).orElseThrow());
  }

  @Transactional
  public IngestionAlertDto dismiss(UserId admin, UUID alertId) {
    IngestAlert alert =
        alerts.findForUpdate(alertId).orElseThrow(AlertRefusedException::unknownAlert);
    if (alert.status() != IngestAlert.Status.OPEN) {
      throw AlertRefusedException.resolved();
    }
    alerts.resolve(alertId, IngestAlert.Status.DISMISSED, admin.value(), clock.instant());
    return toDto(alerts.find(alertId).orElseThrow());
  }

  private static IngestionAlertDto toDto(IngestAlert a) {
    return new IngestionAlertDto(
        a.id(),
        a.datasetId(),
        a.kind().db(),
        a.providerPlayerId(),
        a.matchId(),
        a.reason(),
        a.status().db(),
        a.createdAt(),
        a.resolvedAt());
  }
}
