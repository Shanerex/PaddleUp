package com.paddleup.packs.adapter.cricketdata;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.paddleup.packs.dto.FixtureDto;
import com.paddleup.packs.dto.StatSheetDto;
import com.paddleup.packs.exception.AdapterCallException;
import com.paddleup.packs.service.DataAdapter;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * The free cricketdata.org provider behind {@link DataAdapter}. Each method makes exactly one HTTP
 * call. The key is a query parameter, so no URL, key or provider text is ever put in a log line or
 * an exception: failures carry only a fixed, safe message.
 */
@Component
@EnableConfigurationProperties(CricketdataProperties.class)
public class CricketdataAdapter implements DataAdapter {

  public static final String KEY = "cricketdata";

  private static final Logger LOG = LoggerFactory.getLogger(CricketdataAdapter.class);
  private static final ObjectMapper JSON = new ObjectMapper();
  private static final Pattern PROVIDER_ID =
      Pattern.compile(
          "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

  private final CricketdataProperties properties;
  private final RestClient client;

  @Autowired
  public CricketdataAdapter(CricketdataProperties properties) {
    this(properties, RestClient.builder().requestFactory(factory(properties)));
  }

  /** For tests: a builder already bound to a mock server. */
  CricketdataAdapter(CricketdataProperties properties, RestClient.Builder builder) {
    this.properties = properties;
    this.client = builder.baseUrl(properties.baseUrl()).build();
  }

  private static SimpleClientHttpRequestFactory factory(CricketdataProperties p) {
    var factory = new SimpleClientHttpRequestFactory();
    factory.setConnectTimeout(p.connectTimeout());
    factory.setReadTimeout(p.readTimeout());
    return factory;
  }

  @Override
  public String key() {
    return KEY;
  }

  @Override
  public boolean available() {
    return properties.hasKey();
  }

  @Override
  public List<FixtureDto> listFixtures(Instant from, Instant to) {
    JsonNode body = call("matches", "offset", "0");
    return CricketdataScorecardMapper.fixtures(body, from, to);
  }

  @Override
  public StatSheetDto fetchStats(String externalMatchId) {
    JsonNode body = call("match_scorecard", "id", externalMatchId);
    return CricketdataScorecardMapper.map(externalMatchId, body);
  }

  /**
   * The provider's own player id is already the canonical one, so it maps to itself without a call;
   * anything that is not one of its ids is unknown.
   */
  @Override
  public Optional<String> mapPlayerId(String externalPlayerId) {
    return externalPlayerId != null && PROVIDER_ID.matcher(externalPlayerId).matches()
        ? Optional.of(externalPlayerId)
        : Optional.empty();
  }

  private JsonNode call(String path, String param, String value) {
    if (!properties.hasKey()) {
      throw new AdapterCallException(false, "provider key is not configured");
    }
    LOG.debug("cricketdata call {}", path);
    String body;
    try {
      body =
          client
              .get()
              .uri(
                  u ->
                      u.path("/" + path)
                          .queryParam("apikey", "{k}")
                          .queryParam(param, "{v}")
                          .build(properties.apiKey(), value))
              .retrieve()
              .body(String.class);
    } catch (RestClientResponseException e) {
      int status = e.getStatusCode().value();
      boolean retryable = status == 408 || status == 429 || status >= 500;
      throw new AdapterCallException(retryable, "provider answered HTTP " + status);
    } catch (ResourceAccessException e) {
      throw new AdapterCallException(true, "provider timed out or was unreachable");
    } catch (RestClientException e) {
      throw new AdapterCallException(false, "provider call failed");
    }
    try {
      return JSON.readTree(body == null ? "" : body);
    } catch (JsonProcessingException e) {
      throw new AdapterCallException(false, "provider answer could not be read");
    }
  }
}
