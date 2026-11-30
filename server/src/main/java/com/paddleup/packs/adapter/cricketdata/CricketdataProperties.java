package com.paddleup.packs.adapter.cricketdata;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings under {@code paddleup.adapters.cricketdata}. The key comes from the environment only
 * (PADDLEUP_ADAPTERS_CRICKETDATA_API_KEY); without one the adapter refuses every call instead of
 * contacting the provider. {@link #toString()} never shows the key.
 *
 * @param baseUrl the provider API root
 * @param apiKey the free-tier key, empty when not configured
 * @param connectTimeout how long to wait to connect
 * @param readTimeout how long to wait for the answer
 */
@ConfigurationProperties("paddleup.adapters.cricketdata")
public record CricketdataProperties(
    @DefaultValue("https://api.cricapi.com/v1") String baseUrl,
    @DefaultValue("") String apiKey,
    @DefaultValue("3s") Duration connectTimeout,
    @DefaultValue("10s") Duration readTimeout) {

  public CricketdataProperties {
    if (baseUrl == null || baseUrl.isBlank()) {
      throw new IllegalArgumentException("paddleup.adapters.cricketdata.base-url must be set");
    }
    baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    apiKey = apiKey == null ? "" : apiKey.trim();
    if (connectTimeout == null || connectTimeout.isNegative() || connectTimeout.isZero()) {
      throw new IllegalArgumentException("connect-timeout must be positive");
    }
    if (readTimeout == null || readTimeout.isNegative() || readTimeout.isZero()) {
      throw new IllegalArgumentException("read-timeout must be positive");
    }
  }

  boolean hasKey() {
    return !apiKey.isEmpty();
  }

  @Override
  public String toString() {
    return "CricketdataProperties[baseUrl="
        + baseUrl
        + ", key="
        + (hasKey() ? "<set>" : "<unset>")
        + "]";
  }
}
