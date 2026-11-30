package com.paddleup.packs.adapter.cricketdata;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.read.ListAppender;
import com.paddleup.packs.exception.AdapterCallException;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.time.Instant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.response.MockRestResponseCreators;
import org.springframework.web.client.RestClient;

/**
 * AC-16: with a sentinel key and every log level on, no log line, message or stack trace of a
 * success or of any kind of failure holds the key.
 */
class CricketdataLogCaptureTest {

  private static final String SENTINEL = "SENTINELKEY9876543210";
  private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
  private final Logger root = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
  private Level before;

  @BeforeEach
  void capture() {
    before = root.getLevel();
    root.setLevel(Level.ALL);
    appender.start();
    root.addAppender(appender);
  }

  @AfterEach
  void release() {
    root.detachAppender(appender);
    root.setLevel(before);
  }

  private CricketdataAdapter adapter(MockRestServiceServer[] server) {
    var builder = RestClient.builder();
    server[0] = MockRestServiceServer.bindTo(builder).build();
    return new CricketdataAdapter(
        new CricketdataProperties(
            "https://provider.test/v1",
            SENTINEL,
            java.time.Duration.ofSeconds(1),
            java.time.Duration.ofSeconds(1)),
        builder);
  }

  private static void ignore(Runnable call) {
    try {
      call.run();
    } catch (AdapterCallException expected) {
      // the failure is the point; only the logs matter here
    }
  }

  @Test
  void noLogLineOfASuccessOrAFailureHoldsTheKey() throws IOException {
    var server = new MockRestServiceServer[1];
    var adapter = adapter(server);
    server[0]
        .expect(r -> {})
        .andRespond(
            MockRestResponseCreators.withSuccess(
                CricketdataAdapterContractTest.resource("scorecard-completed.json"),
                MediaType.APPLICATION_JSON));
    server[0]
        .expect(r -> {})
        .andRespond(
            MockRestResponseCreators.withStatus(HttpStatus.TOO_MANY_REQUESTS)
                .body(CricketdataAdapterContractTest.resource("rate-limited.json")));
    server[0]
        .expect(r -> {})
        .andRespond(
            MockRestResponseCreators.withSuccess(
                CricketdataAdapterContractTest.resource("malformed-body.json"),
                MediaType.APPLICATION_JSON));
    server[0]
        .expect(r -> {})
        .andRespond(MockRestResponseCreators.withException(new SocketTimeoutException("t")));
    server[0]
        .expect(r -> {})
        .andRespond(MockRestResponseCreators.withStatus(HttpStatus.UNAUTHORIZED));
    server[0]
        .expect(r -> {})
        .andRespond(
            MockRestResponseCreators.withSuccess(
                CricketdataAdapterContractTest.resource("fixtures.json"),
                MediaType.APPLICATION_JSON));

    adapter.fetchStats(CricketdataAdapterContractTest.DONE);
    for (int i = 0; i < 4; i++) {
      ignore(() -> adapter.fetchStats(CricketdataAdapterContractTest.DONE));
    }
    adapter.listFixtures(
        Instant.parse("2026-11-01T00:00:00Z"), Instant.parse("2026-12-01T00:00:00Z"));

    assertThat(appender.list).isNotEmpty();
    for (ILoggingEvent event : appender.list) {
      String all =
          event.getFormattedMessage()
              + " "
              + event.getLoggerName()
              + " "
              + (event.getThrowableProxy() == null
                  ? ""
                  : ThrowableProxyUtil.asString(event.getThrowableProxy()));
      assertThat(all).as(event.getLoggerName()).doesNotContain(SENTINEL);
    }
  }
}
