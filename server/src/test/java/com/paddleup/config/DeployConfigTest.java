package com.paddleup.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.origin.OriginTrackedValue;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;

/** Pins the deploy-facing defaults in application.yml: they are what the container relies on. */
class DeployConfigTest {

  private static Map<String, Object> yml() throws Exception {
    PropertySource<?> source =
        new YamlPropertySourceLoader().load("app", new ClassPathResource("application.yml")).get(0);
    return ((MapPropertySource) source).getSource();
  }

  private static Object value(String key) throws Exception {
    Object v = yml().get(key);
    return v instanceof OriginTrackedValue t ? t.getValue() : v;
  }

  @Test
  void portFollowsThePortEnvironmentVariable() throws Exception {
    assertThat(value("server.port")).isEqualTo("${PORT:8080}");
  }

  /**
   * The throttle reads X-Forwarded-For itself (ClientAddress). The "framework" and "native"
   * strategies consume that header, so the client address would silently fall back to the proxy's.
   * Redirects and the OAuth redirect URI use paddleup.auth.web-base-url, never the request.
   */
  @Test
  void forwardedHeadersAreLeftIntactForTheThrottle() throws Exception {
    assertThat(value("server.forward-headers-strategy")).isEqualTo("none");
  }
}
