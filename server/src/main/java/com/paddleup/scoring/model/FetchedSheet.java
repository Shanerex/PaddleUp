package com.paddleup.scoring.model;

import com.paddleup.packs.dto.StatSheetDto;
import java.time.Instant;

/** A sheet as last fetched from the provider, and when. */
public record FetchedSheet(StatSheetDto sheet, Instant fetchedAt) {}
