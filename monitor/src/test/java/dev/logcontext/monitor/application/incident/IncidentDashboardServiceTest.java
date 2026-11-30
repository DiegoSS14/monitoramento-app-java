package dev.logcontext.monitor.application.incident;

import dev.logcontext.monitor.core.model.EventOrigin;
import dev.logcontext.monitor.core.model.Fingerprint;
import dev.logcontext.monitor.core.model.Incident;
import dev.logcontext.monitor.core.model.IncidentStatus;
import dev.logcontext.monitor.core.model.LogSeverity;
import dev.logcontext.monitor.core.model.SanitizedLogEvent;
import dev.logcontext.monitor.integration.application.IntegrationUseCases;
import dev.logcontext.monitor.integration.model.IntegratedApplication;
import dev.logcontext.monitor.integration.model.IntegrationInstance;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class IncidentDashboardServiceTest {
    @Test void staleStatusSnapshotBecomesStatusConflict() {
        IncidentDashboardRepository repository = mock(IncidentDashboardRepository.class);
        UUID app = UUID.randomUUID(), id = UUID.randomUUID();
        Instant snapshot = Instant.parse("2026-01-02T00:00:00Z");
        Incident incident = new Incident(id, app, EventOrigin.FILES, new Fingerprint(1, "a".repeat(64), false),
                "org.example.Failure", "org.example.Service", "run", LogSeverity.ERROR, IncidentStatus.OPEN,
                1, snapshot, snapshot, null, null);
        when(repository.findDetail(id)).thenReturn(java.util.Optional.of(
                new IncidentDashboardRepository.IncidentDetailData(incident, "application")));
        when(repository.changeStatus(id, IncidentStatus.OPEN, 1, snapshot, IncidentStatus.RESOLVED)).thenReturn(false);

        IncidentDashboardException conflict = assertThrows(IncidentDashboardException.class,
                () -> new IncidentDashboardService(repository, mock(IntegrationUseCases.class))
                        .changeStatus(id, app, IncidentStatus.OPEN, 1, snapshot, IncidentStatus.RESOLVED));

        assertEquals(IncidentDashboardException.Code.STATUS_CONFLICT, conflict.code());
        verify(repository).changeStatus(id, IncidentStatus.OPEN, 1, snapshot, IncidentStatus.RESOLVED);
    }

    @Test void detailProjectionExposesSafeSamplesAndSuppressesUnknownPolicy() {
        IncidentDashboardRepository repository = mock(IncidentDashboardRepository.class);
        UUID app = UUID.randomUUID(), id = UUID.randomUUID();
        SanitizedLogEvent sample = new SanitizedLogEvent(EventOrigin.FILES, null, LogSeverity.ERROR, Instant.EPOCH,
                Instant.EPOCH, "org.example.Failure", List.of(), "org.example.Service", "run", Set.of("SOURCE_GAP"),
                "rule-based", "detailed-v1", Set.of("THREAD_SUPPRESSED", "SYNTHETIC_SECRET", "A".repeat(65)), null,
                "password=synthetic-secret", "org.example.Service",
                "worker", "at org.example.Service.run(Secret.java:22)");
        Incident incident = new Incident(id, app, EventOrigin.FILES, new Fingerprint(1, "a".repeat(64), true),
                "org.example.Failure", "org.example.Service", "run", LogSeverity.ERROR, IncidentStatus.OPEN,
                1, Instant.EPOCH, Instant.EPOCH, sample, sample);
        when(repository.findDetail(id)).thenReturn(java.util.Optional.of(
                new IncidentDashboardRepository.IncidentDetailData(incident, "application")));
        IncidentDashboardService service = new IncidentDashboardService(repository, mock(IntegrationUseCases.class));
        IncidentDashboardService.SafeIncidentDetail projection = service.detail(id, app);
        assertNotNull(projection.lastSample());
        assertFalse(projection.lastSample().message().contains("synthetic-secret"));
        assertFalse(projection.lastSample().stackTraceText().contains("Secret.java"));
        assertTrue(projection.lastSample().flags().contains("SOURCE_GAP"));
        assertEquals(List.of("THREAD_SUPPRESSED"), projection.lastSample().suppressionReasons());
        assertFalse(projection.lastSample().suppressionReasons().toString().contains("SYNTHETIC_SECRET"));
        assertTrue(projection.lowConfidence());
        assertThrows(IncidentDashboardException.class, () -> service.detail(id, UUID.randomUUID()));

        SanitizedLogEvent unknownPolicy = new SanitizedLogEvent(EventOrigin.FILES, null, LogSeverity.ERROR, Instant.EPOCH,
                Instant.EPOCH, null, List.of(), null, null, Set.of(), "other", "other", Set.of());
        Incident invalid = new Incident(id, app, EventOrigin.FILES, new Fingerprint(1, "b".repeat(64), false),
                null, null, null, LogSeverity.ERROR, IncidentStatus.OPEN, 1, Instant.EPOCH, Instant.EPOCH,
                unknownPolicy, null);
        when(repository.findDetail(id)).thenReturn(java.util.Optional.of(
                new IncidentDashboardRepository.IncidentDetailData(invalid, "application")));
        assertNull(service.detail(id, app).firstSample());
    }

    @Test void starterSummaryUsesLeaseProjectionAndSafeInstanceIdentity() {
        IncidentDashboardRepository repository = mock(IncidentDashboardRepository.class);
        IntegrationUseCases integrations = mock(IntegrationUseCases.class);
        UUID appId = UUID.randomUUID(), instanceId = UUID.randomUUID();
        when(repository.sourceSummary(appId, EventOrigin.STARTER)).thenReturn(IncidentDashboardRepository.SourceSummary.empty());
        IntegrationInstance connected = new IntegrationInstance(appId, instanceId, Instant.EPOCH,
                "http://127.0.0.1:9191/log-context/v1", "1", List.of(), Instant.EPOCH, true, "CONNECTED");
        IntegrationInstance offline = new IntegrationInstance(appId, UUID.randomUUID(), Instant.EPOCH,
                "http://127.0.0.1:9192/log-context/v1", "1", List.of(), Instant.EPOCH, false, "OFFLINE");
        IntegrationInstance invalidPort = new IntegrationInstance(appId, UUID.randomUUID(), Instant.EPOCH,
                "http://127.0.0.1/log-context/v1", "1", List.of(), Instant.EPOCH, true, "CONNECTED");
        IntegratedApplication application = new IntegratedApplication(appId, "key", "name", "org.example",
                "java-spring", true, 0, Instant.EPOCH, Instant.EPOCH,
                List.of(connected, offline, invalidPort), "OFFLINE");
        when(integrations.listApplications()).thenReturn(List.of(application));

        var summary = new IncidentDashboardService(repository, integrations).sourceSummary(appId, EventOrigin.STARTER);

        assertEquals(2, summary.starterInstances().size());
        assertEquals(instanceId, summary.starterInstances().getFirst().instanceId());
        assertEquals(9191, summary.starterInstances().getFirst().port());
        assertTrue(summary.starterInstances().getFirst().connected());
        assertFalse(summary.starterInstances().get(1).connected());
        assertEquals("OFFLINE", summary.starterConnectionState());
        assertEquals(Instant.EPOCH, summary.starterLastReceivedAt());
    }

    @Test void starterWithoutInstancesIsWaiting() {
        IncidentDashboardRepository repository = mock(IncidentDashboardRepository.class);
        IntegrationUseCases integrations = mock(IntegrationUseCases.class);
        UUID appId = UUID.randomUUID();
        when(repository.sourceSummary(appId, EventOrigin.STARTER)).thenReturn(IncidentDashboardRepository.SourceSummary.empty());
        when(integrations.listApplications()).thenReturn(List.of(new IntegratedApplication(appId, "key", "name",
                "org.example", "java-spring", true, 0, Instant.EPOCH, Instant.EPOCH, List.of(), "WAITING")));
        var summary = new IncidentDashboardService(repository, integrations).sourceSummary(appId, EventOrigin.STARTER);
        assertTrue(summary.starterInstances().isEmpty());
        assertEquals("WAITING", summary.starterConnectionState());
    }

    @Test void searchRevalidatesSamplesAndUsesFirstSampleAsFallback() {
        IncidentDashboardRepository repository = mock(IncidentDashboardRepository.class);
        UUID appId = UUID.randomUUID(), id = UUID.randomUUID();
        SanitizedLogEvent sample = new SanitizedLogEvent(EventOrigin.FILES, null, LogSeverity.ERROR, Instant.EPOCH,
                Instant.EPOCH, "org.example.Failure", List.of(), "org.example.Service", "run", Set.of("SOURCE_GAP"),
                "rule-based", "detailed-v1", Set.of("SAFE_REASON"), null, "password=synthetic-secret",
                "org.example.Service", "worker", "token=synthetic-secret");
        Incident incident = new Incident(id, appId, EventOrigin.FILES, new Fingerprint(1, "c".repeat(64), false),
                "org.example.Failure", "org.example.Service", "run", LogSeverity.ERROR, IncidentStatus.OPEN,
                1, Instant.EPOCH, Instant.EPOCH, sample, null);
        when(repository.search(any())).thenReturn(new dev.logcontext.monitor.core.model.IncidentPage(
                List.of(incident), 1, 1, 0, 25));

        var result = new IncidentDashboardService(repository, mock(IntegrationUseCases.class))
                .search(new dev.logcontext.monitor.core.model.IncidentQuery(appId, null, null, null, null, 0, 25));

        Incident mapped = result.incidents().getFirst();
        assertNotNull(mapped.lastSample());
        assertEquals(mapped.firstSample(), mapped.lastSample());
        assertNull(mapped.lastSample().origin());
        assertFalse(mapped.lastSample().message().contains("synthetic-secret"));
        assertFalse(mapped.lastSample().stackTraceText().contains("synthetic-secret"));
        assertTrue(mapped.lastSample().flags().contains("SOURCE_GAP"));
    }

    @Test void dashboardDoesNotExposeSampleWithMismatchedOrigin() {
        IncidentDashboardRepository repository = mock(IncidentDashboardRepository.class);
        UUID appId = UUID.randomUUID(), id = UUID.randomUUID();
        SanitizedLogEvent starterSample = new SanitizedLogEvent(EventOrigin.STARTER, null, LogSeverity.ERROR,
                Instant.EPOCH, Instant.EPOCH, null, List.of(), null, null, Set.of(), "rule-based", "detailed-v1",
                Set.of(), null, "safe text", null, null, null);
        Incident incident = new Incident(id, appId, EventOrigin.FILES, new Fingerprint(1, "d".repeat(64), false),
                "org.example.Failure", "org.example.Service", "run", LogSeverity.ERROR, IncidentStatus.OPEN,
                1, Instant.EPOCH, Instant.EPOCH, starterSample, starterSample);
        when(repository.findDetail(id)).thenReturn(java.util.Optional.of(
                new IncidentDashboardRepository.IncidentDetailData(incident, "application")));
        when(repository.search(any())).thenReturn(new dev.logcontext.monitor.core.model.IncidentPage(
                List.of(incident), 1, 1, 0, 25));
        IncidentDashboardService service = new IncidentDashboardService(repository, mock(IntegrationUseCases.class));

        assertNull(service.detail(id, appId).firstSample());
        assertNull(service.search(new dev.logcontext.monitor.core.model.IncidentQuery(appId, null, null, null, null, 0, 25))
                .incidents().getFirst().firstSample());
    }
}
