package com.paddleup.packs.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.paddleup.packs.PackTestSupport;
import com.paddleup.packs.dto.StatLineDto;
import com.paddleup.packs.dto.StatSheetDto;
import com.paddleup.packs.exception.AdapterCallException;
import com.paddleup.support.StubFootballAdapter;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** AC-1: the stub football adapter passes the adapter contract with zero core changes. */
class StubFootballAdapterContractTest extends DataAdapterContractTest {

  static final Path WITH_KEY =
      Path.of("src/test/resources/packs-adapter/with-key").toAbsolutePath();

  @Configuration
  static class Adapters {
    @Bean
    StubFootballAdapter stubFootballAdapter() {
      return new StubFootballAdapter();
    }
  }

  private final StubFootballAdapter stub = new StubFootballAdapter();
  private final PackService[] packs = new PackService[1];

  @BeforeEach
  void script() {
    stub.serve(
            "done",
            new StatSheetDto(
                "done",
                List.of(
                    new StatLineDto(
                        "ext-7",
                        Map.of("goals", new BigDecimal("2"), "assists", BigDecimal.ONE),
                        Map.of("goals", Map.of("penalty", 1)))),
                true,
                Instant.parse("2027-04-01T16:00:00Z")))
        .serve("open", new StatSheetDto("open", List.of(), false, null))
        .knowPlayer("ext-7", "player-7");
    PackTestSupport.runner(WITH_KEY, Adapters.class)
        .run(ctx -> packs[0] = ctx.getBean(PackService.class));
  }

  @Override
  protected DataAdapter adapter() {
    return stub;
  }

  @Override
  protected List<String> schemaProblems(StatSheetDto sheet) {
    return packs[0].validateStatSheet("stub-football", sheet);
  }

  @Override
  protected String completedMatchId() {
    return "done";
  }

  @Override
  protected String notCompletedMatchId() {
    return "open";
  }

  @Override
  protected String knownExternalPlayerId() {
    return "ext-7";
  }

  @Override
  protected String unknownExternalPlayerId() {
    return "ext-404";
  }

  @Override
  protected int providerCalls() {
    return stub.calls();
  }

  @Override
  protected void failNextCallTransiently() {
    stub.failNext(new AdapterCallException(true, "provider timed out"));
  }

  @Override
  protected void failNextCallPermanently() {
    stub.failNext(new AdapterCallException(false, "provider answer could not be read"));
  }

  @Test
  void thePackResolvesTheStubAdapterByKey() {
    PackTestSupport.runner(WITH_KEY, Adapters.class)
        .run(
            ctx ->
                assertThat(ctx.getBean(PackService.class).adapterFor("stub-football"))
                    .containsInstanceOf(StubFootballAdapter.class));
  }
}
