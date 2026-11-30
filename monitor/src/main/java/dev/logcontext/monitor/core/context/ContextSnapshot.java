package dev.logcontext.monitor.core.context;

import dev.logcontext.monitor.core.model.IncidentStatus;
import dev.logcontext.monitor.core.model.LogSeverity;
import dev.logcontext.monitor.core.model.SanitizedLogEvent;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/** Sanitized, bounded-by-formatter projection used to render one incident context. */
public record ContextSnapshot(String applicationName, String basePackage, String parserId,
                              UUID applicationId, UUID incidentId, int fingerprintVersion,
                              String fingerprint, LogSeverity severity, IncidentStatus status,
                              long occurrenceCount, Instant firstSeen, Instant lastSeen,
                              String rootExceptionClass, String applicationFrameClass,
                              String applicationFrameMethod, SanitizedLogEvent sample,
                              String sampleSelection, boolean truncated, Set<String> missingData) {
    public ContextSnapshot {
        missingData = Set.copyOf(missingData == null ? Set.of() : missingData);
    }
}
