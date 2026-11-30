package dev.logcontext.monitor.core.model;

import java.time.Instant;
import java.util.UUID;

public record Incident(UUID id, UUID applicationId, EventOrigin origin, Fingerprint fingerprint, String rootExceptionClass,
                       String applicationFrameClass, String applicationFrameMethod, LogSeverity severity,
                       IncidentStatus status, long occurrenceCount, Instant firstSeen, Instant lastSeen,
                       SanitizedLogEvent firstSample, SanitizedLogEvent lastSample) { }
