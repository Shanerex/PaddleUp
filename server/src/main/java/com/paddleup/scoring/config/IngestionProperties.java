package com.paddleup.scoring.config;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.scheduling.support.CronExpression;

/**
 * Settings under {@code paddleup.ingestion}; every limit is configuration. {@code nightlyCron} is a
 * Spring cron in UTC, and {@code -} turns the nightly job off.
 *
 * @param enabled master switch, off by default: when false the nightly job is not scheduled and
 *     every ingestion trigger is refused with {@code ingestion_disabled}
 * @param nightlyCron when the nightly run starts (UTC)
 * @param refetchDays how many days after completion a nightly run re-fetches an applied match
 * @param nightlyAttempts how many looks a nightly run gives a match that is not completed or failed
 *     before it stops retrying it (a Commissioner or admin run still can)
 * @param commissionerCooldown the least time between two Commissioner runs of one room
 * @param roomDailyCalls provider calls one room's Commissioner runs may spend per UTC day
 * @param fetchReuse how long a fetched sheet is reused by any run; zero turns reuse off
 * @param dailyCalls provider calls per UTC day across every run
 * @param nightlyReserve the part of {@code dailyCalls} only the nightly run may spend
 * @param runCallCap provider calls one run may make
 * @param retries how many times a transient error is retried
 * @param backoff the wait before each retry; the last one repeats when there are more retries
 * @param sync run triggered work on the calling thread, for tests
 */
@ConfigurationProperties("paddleup.ingestion")
public record IngestionProperties(
    @DefaultValue("false") boolean enabled,
    @DefaultValue("0 30 2 * * *") String nightlyCron,
    @DefaultValue("7") int refetchDays,
    @DefaultValue("5") int nightlyAttempts,
    @DefaultValue("15m") Duration commissionerCooldown,
    @DefaultValue("10") int roomDailyCalls,
    @DefaultValue("15m") Duration fetchReuse,
    @DefaultValue("100") int dailyCalls,
    @DefaultValue("40") int nightlyReserve,
    @DefaultValue("30") int runCallCap,
    @DefaultValue("3") int retries,
    @DefaultValue("1s,2s,4s") List<Duration> backoff,
    @DefaultValue("false") boolean sync) {

  public IngestionProperties {
    backoff = backoff == null ? List.of() : List.copyOf(backoff);
    if (nightlyCron == null || nightlyCron.isBlank()) {
      throw new IllegalArgumentException("paddleup.ingestion.nightly-cron must be set, or '-'");
    }
    if (!"-".equals(nightlyCron) && !CronExpression.isValidExpression(nightlyCron)) {
      throw new IllegalArgumentException("paddleup.ingestion.nightly-cron is not a cron");
    }
    require(refetchDays >= 1, "refetch-days must be at least 1");
    require(nightlyAttempts >= 1, "nightly-attempts must be at least 1");
    require(commissionerCooldown != null && !commissionerCooldown.isNegative(), "cooldown >= 0");
    require(fetchReuse != null && !fetchReuse.isNegative(), "fetch-reuse must be 0 or more");
    require(roomDailyCalls >= 1, "room-daily-calls must be at least 1");
    require(dailyCalls >= 1, "daily-calls must be at least 1");
    require(nightlyReserve >= 0 && nightlyReserve <= dailyCalls, "nightly-reserve in 0..daily");
    require(runCallCap >= 1, "run-call-cap must be at least 1");
    require(retries >= 0, "retries must be 0 or more");
    require(retries == 0 || !backoff.isEmpty(), "backoff needs a wait when retries > 0");
    require(backoff.stream().noneMatch(Duration::isNegative), "backoff waits must not be negative");
  }

  private static void require(boolean ok, String message) {
    if (!ok) {
      throw new IllegalArgumentException("paddleup.ingestion: " + message);
    }
  }

  /** True when the nightly job is switched off. */
  public boolean nightlyOff() {
    return "-".equals(nightlyCron);
  }

  /** The wait before retry number {@code attempt} (1 is the first retry). */
  public Duration backoffFor(int attempt) {
    return backoff.get(Math.min(attempt, backoff.size()) - 1);
  }

  /** Calls the non-nightly runs may spend per day. */
  public int onDemandDailyCalls() {
    return dailyCalls - nightlyReserve;
  }
}
