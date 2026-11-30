package dev.logcontext.monitor.integration.application;

import dev.logcontext.monitor.core.model.IngestionResult;
import dev.logcontext.monitor.core.model.StarterCheckpoint;
import java.util.UUID;

public interface IntegrationIngestionUseCases {
    IngestionResult ingest(UUID applicationId, UUID instanceId, StarterCheckpoint checkpoint);
}
