package com.paddleup.packs.exception;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class AdapterCallExceptionTest {

  @Test
  void carriesTheRetryableFlagAndTheSafeMessage() {
    var transient_ = new AdapterCallException(true, "provider timed out");
    var permanent = new AdapterCallException(false, "provider refused the request (404)");

    assertThat(transient_.retryable()).isTrue();
    assertThat(transient_.getMessage()).isEqualTo("provider timed out");
    assertThat(permanent.retryable()).isFalse();
  }

  @Test
  void aDailyQuotaAnswerIsNotRetryableAndSaysSo() {
    var quota = AdapterCallException.quotaExhausted("provider daily quota reached");

    assertThat(quota.quotaExhausted()).isTrue();
    assertThat(quota.retryable()).isFalse();
    assertThat(quota.getMessage()).isEqualTo("provider daily quota reached");
    assertThat(new AdapterCallException(true, "x").quotaExhausted()).isFalse();
  }
}
