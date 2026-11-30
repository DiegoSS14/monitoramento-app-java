package dev.logcontext.monitor.core.port;

import java.time.Instant;

public interface IncidentRetention {
    int prune(Instant now, int retentionDays, int maxIncidents, int batchSize);
}
