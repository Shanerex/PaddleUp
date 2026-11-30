package com.paddleup.support;

import com.paddleup.packs.dto.FixtureDto;
import com.paddleup.packs.dto.StatSheetDto;
import com.paddleup.packs.exception.AdapterCallException;
import com.paddleup.packs.service.DataAdapter;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Test-only adapter for the stub football pack (key {@code stub-feed}). It serves scripted sheets,
 * counts its provider calls and can fail the next calls, so the contract test and the ingestion
 * tests need no provider.
 */
public class StubFootballAdapter implements DataAdapter {

  public static final String KEY = "stub-feed";

  private final Map<String, StatSheetDto> sheets = new ConcurrentHashMap<>();
  private final Map<String, String> players = new ConcurrentHashMap<>();
  private final ConcurrentLinkedDeque<AdapterCallException> failures =
      new ConcurrentLinkedDeque<>();
  private final AtomicInteger calls = new AtomicInteger();
  private volatile Consumer<String> beforeFetch = id -> {};
  private volatile boolean available = true;

  @Override
  public boolean available() {
    return available;
  }

  /** Whether the provider is configured; false models a missing key. */
  public void setAvailable(boolean available) {
    this.available = available;
  }

  @Override
  public String key() {
    return KEY;
  }

  @Override
  public List<FixtureDto> listFixtures(Instant from, Instant to) {
    calls.incrementAndGet();
    failIfScripted();
    return sheets.keySet().stream()
        .sorted()
        .map(id -> new FixtureDto(id, from, List.of("home", "away"), "scheduled"))
        .toList();
  }

  @Override
  public StatSheetDto fetchStats(String externalMatchId) {
    calls.incrementAndGet();
    beforeFetch.accept(externalMatchId);
    failIfScripted();
    StatSheetDto sheet = sheets.get(externalMatchId);
    if (sheet == null) {
      throw new AdapterCallException(false, "provider has no match " + externalMatchId);
    }
    return sheet;
  }

  @Override
  public Optional<String> mapPlayerId(String externalPlayerId) {
    return Optional.ofNullable(players.get(externalPlayerId));
  }

  private void failIfScripted() {
    AdapterCallException next = failures.pollFirst();
    if (next != null) {
      throw next;
    }
  }

  /** Serves this sheet for the match from now on. */
  public StubFootballAdapter serve(String matchId, StatSheetDto sheet) {
    sheets.put(matchId, sheet);
    return this;
  }

  /** Maps an external player id to the canonical provider id. */
  public StubFootballAdapter knowPlayer(String externalId, String canonicalId) {
    players.put(externalId, canonicalId);
    return this;
  }

  /** The next provider call throws this, then calls go back to normal. */
  public StubFootballAdapter failNext(AdapterCallException failure) {
    failures.addLast(failure);
    return this;
  }

  /** Runs before each fetch, e.g. to look at the database or to throw as a killed process would. */
  public void onFetch(Consumer<String> hook) {
    this.beforeFetch = hook;
  }

  /** Provider calls made since the last reset. */
  public int calls() {
    return calls.get();
  }

  public void reset() {
    sheets.clear();
    players.clear();
    failures.clear();
    calls.set(0);
    beforeFetch = id -> {};
    available = true;
  }
}
