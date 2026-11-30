package dev.logcontext.monitor.application.ingestion;

import dev.logcontext.monitor.core.model.StarterCheckpoint;
import dev.logcontext.monitor.core.port.*;
import dev.logcontext.monitor.integration.application.*;
import dev.logcontext.monitor.integration.model.IntegratedApplication;
import dev.logcontext.monitor.integration.model.IntegrationInstance;
import dev.logcontext.protocol.EventBatchResponse;
import dev.logcontext.protocol.InfoResponse;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class StarterPollingRegressionTest {
    @Test void unavailableInstanceDoesNotBlockHealthyInstanceAndDisabledApplicationIsSkipped() {
        UUID app = UUID.randomUUID(), disabled = UUID.randomUUID();
        var failed = instance(app, "http://127.0.0.1:11001/log-context/v1", true);
        var healthy = instance(app, "http://127.0.0.1:11002/log-context/v1", true);
        var offline = instance(app, "http://127.0.0.1:11003/log-context/v1", false);
        var disabledInstance = instance(disabled, "http://127.0.0.1:11004/log-context/v1", true);
        var integrations = mock(IntegrationUseCases.class);
        when(integrations.listApplications()).thenReturn(List.of(application(disabled, false, List.of(disabledInstance)),
                application(app, true, List.of(failed, healthy, offline))));
        var client = mock(StarterInfoClient.class);
        when(client.info(failed.advertisedBaseUrl())).thenThrow(new IllegalStateException("synthetic unavailable"));
        when(client.info(healthy.advertisedBaseUrl())).thenReturn(new InfoResponse(1, app, healthy.instanceId(),
                "fixture", "org.example", Instant.EPOCH, "1", List.of(), false));
        var work = mock(IngestionUnitOfWork.class);
        when(work.available()).thenReturn(true);
        when(work.starterCheckpoint(app, healthy.instanceId())).thenReturn(new StarterCheckpoint(app, healthy.instanceId(), 7));
        var batch = new EventBatchResponse(1, app, healthy.instanceId(), List.of(), 1, 7, 7, false);
        var properties = new IngestionProperties();
        when(client.events(healthy.advertisedBaseUrl(), healthy.instanceId(), 7, properties.getStarterBatchSize())).thenReturn(batch);
        var coordinator = mock(IngestionCoordinator.class);
        var integrationProperties = new IntegrationProperties();
        integrationProperties.setToken("synthetic-test-token");
        var files = mock(MonitoredApplicationRepository.class);
        when(files.findAll()).thenReturn(List.of());
        try (var scheduler = new LogIngestionScheduler(files, integrationProperties, mock(LogSourceReader.class), work,
                mock(IncidentRetention.class), coordinator, client, integrations, Clock.systemUTC(), properties)) {
            scheduler.start();
            assertDoesNotThrow(scheduler::poll);
            verify(coordinator).consumeStarterBatch(app, healthy.instanceId(), batch);
            verify(client, never()).info(disabledInstance.advertisedBaseUrl());
            verify(client, never()).info(offline.advertisedBaseUrl());
            verify(client).events(healthy.advertisedBaseUrl(), healthy.instanceId(), 7, properties.getStarterBatchSize());

            clearInvocations(coordinator);
            when(client.events(healthy.advertisedBaseUrl(), healthy.instanceId(), 7, properties.getStarterBatchSize()))
                    .thenReturn(new EventBatchResponse(1, UUID.randomUUID(), healthy.instanceId(), List.of(), 1, 7, 7, false));
            assertDoesNotThrow(scheduler::poll);
            verifyNoInteractions(coordinator);

            clearInvocations(client);
            when(client.info(healthy.advertisedBaseUrl())).thenReturn(new InfoResponse(1, app, UUID.randomUUID(),
                    "fixture", "org.example", Instant.EPOCH, "1", List.of(), false));
            assertDoesNotThrow(scheduler::poll);
            verify(client, never()).events(eq(healthy.advertisedBaseUrl()), any(UUID.class), anyLong(), anyInt());
            verifyNoInteractions(coordinator);
        }
    }

    private IntegrationInstance instance(UUID app, String endpoint, boolean connected) {
        return new IntegrationInstance(app, UUID.randomUUID(), Instant.EPOCH, endpoint, "1", List.of(),
                Instant.EPOCH, connected, connected ? "CONNECTED" : "DISCONNECTED");
    }

    private IntegratedApplication application(UUID app, boolean enabled, List<IntegrationInstance> instances) {
        return new IntegratedApplication(app, "fixture", "fixture", "org.example", "java-spring", enabled,
                0, Instant.EPOCH, Instant.EPOCH, instances, "CONNECTED");
    }
}
