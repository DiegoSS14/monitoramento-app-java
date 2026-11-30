package dev.logcontext.monitor.core.model;

import java.time.Instant;
import java.util.UUID;

/** Validated, bounded search criteria for one stable application selection. */
public record IncidentQuery(UUID applicationId, LogSeverity severity, IncidentStatus status,
                            Instant fromInclusive, Instant toExclusive, int page, int size) {
    public static final int DEFAULT_SIZE = 25;
    public static final int MAX_SIZE = 100;

    public IncidentQuery {
        if (applicationId == null || page < 0 || size < 1 || size > MAX_SIZE
                || (fromInclusive != null && toExclusive != null && !fromInclusive.isBefore(toExclusive))) {
            throw new IllegalArgumentException("Invalid incident query");
        }
    }
}
