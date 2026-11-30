package dev.logcontext.monitor.core.model;

import java.time.Instant;
import java.util.UUID;

public record Occurrence(UUID id, UUID incidentId, String replayKey, Instant occurredAt,
                         Instant ingestedAt, SanitizedLogEvent event) { }
