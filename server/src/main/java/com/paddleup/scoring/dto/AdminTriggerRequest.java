package com.paddleup.scoring.dto;

import java.util.List;
import java.util.UUID;

/** An app admin's request to ingest a dataset's named matches, or every due match when omitted. */
public record AdminTriggerRequest(UUID datasetId, List<String> matchIds) {}
