package dev.logcontext.monitor.application.incident;

import dev.logcontext.monitor.core.model.IncidentStatus;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.UUID;

@Service
public class IncidentStatusUpdateService {
    private final IncidentDashboardService dashboard;

    public IncidentStatusUpdateService(IncidentDashboardService dashboard) {
        this.dashboard = dashboard;
    }

    public void update(UUID incidentId, UUID applicationId, IncidentStatus expected, long expectedOccurrenceCount,
                       Instant expectedLastSeen, IncidentStatus replacement) {
        dashboard.changeStatus(incidentId, applicationId, expected, expectedOccurrenceCount, expectedLastSeen, replacement);
    }
}
