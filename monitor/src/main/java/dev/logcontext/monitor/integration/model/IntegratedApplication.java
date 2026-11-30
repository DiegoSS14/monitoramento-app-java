package dev.logcontext.monitor.integration.model;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record IntegratedApplication(UUID id, String applicationKey, String name,
                                   String basePackage, String parserId, boolean enabled,
                                   long version, Instant createdAt, Instant updatedAt,
                                   List<IntegrationInstance> instances,
                                   String connectionState) {
    public IntegratedApplication {
        instances = List.copyOf(instances);
    }
}
