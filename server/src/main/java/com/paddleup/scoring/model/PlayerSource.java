package com.paddleup.scoring.model;

/** Where one player's stats in one match came from: the provider, a manual value, or both. */
public record PlayerSource(boolean provider, boolean manual) {}
