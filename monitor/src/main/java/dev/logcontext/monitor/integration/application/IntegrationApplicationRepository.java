package dev.logcontext.monitor.integration.application;

import dev.logcontext.monitor.integration.model.IntegratedApplication;
import dev.logcontext.protocol.RegistrationRequest;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface IntegrationApplicationRepository {
    default void lockCapacity() { }
    Optional<IntegratedApplication> findByKey(String key, Instant monitorStartedAt);
    List<IntegratedApplication> findAll(Instant monitorStartedAt);
    Optional<IntegratedApplication> findById(UUID id, Instant monitorStartedAt);
    long count();
    long countEnabled();
    void edit(UUID id, String name, String basePackage, long expectedVersion, Instant updatedAt);
    void setEnabled(UUID id, boolean enabled, long expectedVersion, Instant updatedAt);
    IntegratedApplication register(RegistrationRequest request, Instant receivedAt, Instant monitorStartedAt);
    void heartbeat(String applicationKey, UUID instanceId, Instant bootTime, String advertisedBaseUrl,
                   String protocolVersion, Instant receivedAt);
}
