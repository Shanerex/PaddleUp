package com.paddleup.scoring.service;

import java.time.Duration;

/** Waits between provider retries; a test swaps it for one that does not wait. */
@FunctionalInterface
public interface Sleeper {

  void sleep(Duration duration) throws InterruptedException;
}
