package dev.logcontext.monitor.application.incident;

import dev.logcontext.monitor.core.model.EventOrigin;
import dev.logcontext.monitor.core.model.Incident;
import dev.logcontext.monitor.core.model.IncidentStatus;
import dev.logcontext.monitor.core.port.IncidentQueryRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistence-backed safe projections required by the incident dashboard. */
public interface IncidentDashboardRepository extends IncidentQueryRepository {
    List<ApplicationChoice> applicationChoices();
    SourceSummary sourceSummary(UUID applicationId, EventOrigin origin);
    Optional<IncidentDetailData> findDetail(UUID incidentId);
    boolean changeStatus(UUID incidentId, IncidentStatus expected, long expectedOccurrenceCount,
                         Instant expectedLastSeen, IncidentStatus replacement);

    record ApplicationChoice(UUID id, String name, EventOrigin origin, boolean enabled) { }

    record FileSource(UUID id, String type, String state) { }

    record SourceSummary(List<FileSource> files, List<StarterInstanceSummary> starterInstances,
                         String starterConnectionState, boolean starterGap) {
        public SourceSummary {
            files = List.copyOf(files);
            starterInstances = List.copyOf(starterInstances);
        }
        public static SourceSummary empty() {
            return new SourceSummary(List.of(), List.of(), "WAITING", false);
        }
        public int starterInstanceCount() { return starterInstances.size(); }
        public Instant starterLastReceivedAt() {
            return starterInstances.stream().map(StarterInstanceSummary::lastReceivedAt)
                    .filter(java.util.Objects::nonNull).max(Instant::compareTo).orElse(null);
        }
    }

    record StarterInstanceSummary(UUID applicationId, UUID instanceId, int port,
                                  Instant lastReceivedAt, boolean connected) { }

    record IncidentDetailData(Incident incident, String applicationName) { }
}
