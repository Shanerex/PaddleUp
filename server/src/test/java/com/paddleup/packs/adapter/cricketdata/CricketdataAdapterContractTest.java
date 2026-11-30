package com.paddleup.packs.adapter.cricketdata;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.paddleup.packs.PackTestSupport;
import com.paddleup.packs.dto.StatSheetDto;
import com.paddleup.packs.exception.AdapterCallException;
import com.paddleup.packs.service.DataAdapter;
import com.paddleup.packs.service.DataAdapterContractTest;
import com.paddleup.packs.service.PackService;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpRequest;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.response.MockRestResponseCreators;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * AC-1, AC-14, AC-16: the provider adapter passes the adapter contract on the recorded files with
 * the network off (MockRestServiceServer), and keeps its key out of every failure.
 */
class CricketdataAdapterContractTest extends DataAdapterContractTest {

  static final String SENTINEL = "SENTINELKEY0123456789";
  static final String BASE = "https://provider.test/v1";
  static final String DONE = CricketdataScorecardMapperTest.MATCH;
  static final String OPEN = "597a0b0e-59c7-4829-9e89-6eec4f167084";

  static CricketdataProperties props(String key) {
    return new CricketdataProperties(BASE, key, Duration.ofSeconds(1), Duration.ofSeconds(1));
  }

  static String resource(String name) {
    try (var in =
        CricketdataAdapterContractTest.class.getResourceAsStream("/adapters/cricketdata/" + name)) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  @FunctionalInterface
  interface Script {
    ClientHttpResponse apply(ClientHttpRequest request) throws IOException;
  }

  private final AtomicInteger calls = new AtomicInteger();
  private final ConcurrentLinkedDeque<Script> scripted = new ConcurrentLinkedDeque<>();
  private final List<String> requestedUris = new java.util.concurrent.CopyOnWriteArrayList<>();
  private CricketdataAdapter adapter;
  private PackService packs;

  @BeforeEach
  void serve() {
    var builder = RestClient.builder();
    MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    server
        .expect(ExpectedCount.manyTimes(), request -> {})
        .andRespond(
            request -> {
              calls.incrementAndGet();
              requestedUris.add(request.getURI().toString());
              var next = scripted.poll();
              if (next != null) {
                return next.apply(request);
              }
              var uri = UriComponentsBuilder.fromUri(request.getURI()).build();
              String path = uri.getPath();
              if (path.endsWith("/matches")) {
                return MockRestResponseCreators.withSuccess(
                        resource("fixtures.json"), MediaType.APPLICATION_JSON)
                    .createResponse(request);
              }
              String id = uri.getQueryParams().getFirst("id");
              String file =
                  DONE.equals(id) ? "scorecard-completed.json" : "scorecard-not-completed.json";
              return MockRestResponseCreators.withSuccess(
                      resource(file), MediaType.APPLICATION_JSON)
                  .createResponse(request);
            });
    adapter = new CricketdataAdapter(props(SENTINEL), builder);
    PackTestSupport.runner(Path.of("../packs").toAbsolutePath())
        .run(ctx -> packs = ctx.getBean(PackService.class));
  }

  private void script(Script next) {
    scripted.add(next);
  }

  @Override
  protected DataAdapter adapter() {
    return adapter;
  }

  @Override
  protected List<String> schemaProblems(StatSheetDto sheet) {
    return packs.validateStatSheet("cricket-t20", sheet);
  }

  @Override
  protected String completedMatchId() {
    return DONE;
  }

  @Override
  protected String notCompletedMatchId() {
    return OPEN;
  }

  @Override
  protected String knownExternalPlayerId() {
    return CricketdataScorecardMapperTest.AINNA;
  }

  @Override
  protected String unknownExternalPlayerId() {
    return "ext-404";
  }

  @Override
  protected int providerCalls() {
    return calls.get();
  }

  @Override
  protected void failNextCallTransiently() {
    script(
        request ->
            MockRestResponseCreators.withStatus(HttpStatus.TOO_MANY_REQUESTS)
                .body(resource("rate-limited.json"))
                .contentType(MediaType.APPLICATION_JSON)
                .createResponse(request));
  }

  @Override
  protected void failNextCallPermanently() {
    script(
        request ->
            MockRestResponseCreators.withSuccess(
                    resource("malformed-body.json"), MediaType.APPLICATION_JSON)
                .createResponse(request));
  }

  @Test
  void theKeyAndMatchIdTravelAsQueryParametersOfTheRightMethod() {
    adapter.fetchStats(DONE);
    adapter.listFixtures(
        Instant.parse("2027-01-01T00:00:00Z"), Instant.parse("2027-02-01T00:00:00Z"));

    assertThat(requestedUris.get(0))
        .startsWith(BASE + "/match_scorecard?")
        .contains("apikey=" + SENTINEL)
        .contains("id=" + DONE);
    assertThat(requestedUris.get(1)).startsWith(BASE + "/matches?").contains("offset=0");
  }

  @Test
  void anUnreadableRateLimitedUnauthorisedOrServerAnswerNeverNamesTheKeyOrTheUrl() {
    script(request -> raw(request, HttpStatus.UNAUTHORIZED));
    script(request -> raw(request, HttpStatus.INTERNAL_SERVER_ERROR));
    script(request -> raw(request, HttpStatus.BAD_GATEWAY));

    var unauthorised = thrown();
    var server = thrown();
    var gateway = thrown();

    assertThat(unauthorised.retryable()).isFalse();
    assertThat(server.retryable()).isTrue();
    assertThat(gateway.retryable()).isTrue();
    for (var e : List.of(unauthorised, server, gateway)) {
      assertThat(e.getMessage()).doesNotContain(SENTINEL, "http", "provider.test");
      assertThat(e.getCause()).isNull();
    }
  }

  @Test
  void aTimeoutIsRetryableAndSafe() {
    script(
        request ->
            MockRestResponseCreators.withException(new SocketTimeoutException("Read timed out"))
                .createResponse(request));

    var e = thrown();

    assertThat(e.retryable()).isTrue();
    assertThat(e.getMessage()).doesNotContain(SENTINEL, "http", "provider.test");
    assertThat(e.getCause()).isNull();
  }

  @Test
  void aKeyThatIsNotConfiguredRefusesWithoutACall() {
    var unconfigured = new CricketdataAdapter(props(""), RestClient.builder());

    assertThatThrownBy(() -> unconfigured.fetchStats(DONE))
        .isInstanceOfSatisfying(
            AdapterCallException.class,
            e -> {
              assertThat(e.retryable()).isFalse();
              assertThat(e.getMessage()).contains("not configured");
            });
    assertThat(calls.get()).isZero();
  }

  @Test
  void theAdapterIsAvailableOnlyWithAKey() {
    assertThat(new CricketdataAdapter(props(""), RestClient.builder()).available()).isFalse();
    assertThat(adapter.available()).isTrue();
  }

  @Test
  void thePropertiesNeverPrintTheKey() {
    assertThat(props(SENTINEL).toString()).doesNotContain(SENTINEL);
  }

  @Test
  void theAdapterKeyIsTheOneThePackWillName() {
    assertThat(adapter.key()).isEqualTo("cricketdata");
  }

  private AdapterCallException thrown() {
    try {
      adapter.fetchStats(DONE);
    } catch (AdapterCallException e) {
      return e;
    }
    throw new AssertionError("expected an AdapterCallException");
  }

  private static ClientHttpResponse raw(ClientHttpRequest request, HttpStatus status)
      throws IOException {
    return MockRestResponseCreators.withStatus(status)
        .body("{\"reason\":\"ERR: apikey=" + SENTINEL + " " + BASE + "\"}")
        .contentType(MediaType.APPLICATION_JSON)
        .createResponse(request);
  }
}
