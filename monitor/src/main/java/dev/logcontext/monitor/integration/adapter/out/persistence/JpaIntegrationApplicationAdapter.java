package dev.logcontext.monitor.integration.adapter.out.persistence;

import dev.logcontext.monitor.core.model.MonitoredApplication;
import dev.logcontext.monitor.core.model.ApplicationValidation;
import dev.logcontext.monitor.core.port.MonitoredApplicationRepository;
import dev.logcontext.monitor.application.target.TargetApplicationException;
import dev.logcontext.monitor.application.target.TargetErrorCode;
import dev.logcontext.monitor.integration.application.IntegrationApplicationRepository;
import dev.logcontext.monitor.integration.application.IntegrationErrorCode;
import dev.logcontext.monitor.integration.application.IntegrationException;
import dev.logcontext.monitor.integration.model.IntegratedApplication;
import dev.logcontext.monitor.integration.model.IntegrationInstance;
import dev.logcontext.protocol.RegistrationRequest;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.Clock;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
@Transactional
public class JpaIntegrationApplicationAdapter implements IntegrationApplicationRepository {
    private final SpringDataIntegratedApplicationRepository applications;
    private final SpringDataIntegratedInstanceRepository instances;
    private final MonitoredApplicationRepository fileApplications;
    private final Clock clock;
    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbc;
    private volatile Instant monitorStartedAt = Instant.now();

    public JpaIntegrationApplicationAdapter(SpringDataIntegratedApplicationRepository applications,
                                            SpringDataIntegratedInstanceRepository instances,
                                            MonitoredApplicationRepository fileApplications,
                                            Clock clock) {
        this.applications = applications;
        this.instances = instances;
        this.fileApplications = fileApplications;
        this.clock = clock;
    }

    public void setMonitorStartedAt(Instant value) { this.monitorStartedAt = value; }

    @Override
    @Transactional(readOnly = true)
    public Optional<IntegratedApplication> findByKey(String key, Instant startedAt) {
        return applications.findByApplicationKey(key).map(entity -> toModel(entity, startedAt));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<IntegratedApplication> findById(UUID id, Instant startedAt) {
        return applications.findById(id).map(entity -> toModel(entity, startedAt));
    }

    @Override
    public void edit(UUID id, String name, String basePackage, long expectedVersion, Instant updatedAt) {
        IntegratedApplicationEntity entity = forUpdate(id, expectedVersion);
        entity.edit(name, basePackage, updatedAt);
        applications.saveAndFlush(entity);
    }

    @Override
    public void setEnabled(UUID id, boolean enabled, long expectedVersion, Instant updatedAt) {
        IntegratedApplicationEntity entity = forUpdate(id, expectedVersion);
        entity.enabled(enabled, updatedAt);
        applications.saveAndFlush(entity);
    }

    private IntegratedApplicationEntity forUpdate(UUID id, long expectedVersion) {
        IntegratedApplicationEntity entity = applications.findById(id)
                .orElseThrow(() -> new TargetApplicationException(TargetErrorCode.APPLICATION_NOT_FOUND));
        if (entity.getVersion() != expectedVersion) throw new TargetApplicationException(TargetErrorCode.VERSION_CONFLICT);
        return entity;
    }

    @Override
    @Transactional(readOnly = true)
    public List<IntegratedApplication> findAll(Instant startedAt) {
        return applications.findAll().stream().map(entity -> toModel(entity, startedAt)).toList();
    }


    @Override public long count() { return applications.count(); }
    @Override public long countEnabled() { return applications.countByEnabledTrue(); }
    @Override public void lockCapacity() {
        jdbc.queryForObject("SELECT marker FROM monitor_installation WHERE installation_key='baseline' FOR UPDATE", String.class);
    }

    @Override
    public IntegratedApplication register(RegistrationRequest request, Instant receivedAt, Instant startedAt) {
        if (jdbc != null) lockCapacity();
        if (!ApplicationValidation.isValidName(request.name())
                || !request.applicationKey().matches("[A-Za-z0-9][A-Za-z0-9._-]{0,79}")) {
            throw new IntegrationException(IntegrationErrorCode.INVALID_REQUEST);
        }
        if (request.basePackage() != null
                && !ApplicationValidation.isValidBasePackage(request.basePackage())) {
            throw new IntegrationException(IntegrationErrorCode.INVALID_REQUEST);
        }
        IntegratedApplicationEntity entity = applications.findByApplicationKey(request.applicationKey()).orElse(null);
        if (entity == null) {
            if (fileApplications.count() >= MonitoredApplication.MAX_APPLICATIONS) {
                throw new IntegrationException(IntegrationErrorCode.APPLICATION_LIMIT);
            }
            if (fileApplications.countEnabled() >= MonitoredApplication.MAX_ENABLED_APPLICATIONS) {
                throw new IntegrationException(IntegrationErrorCode.ENABLED_LIMIT);
            }
            entity = new IntegratedApplicationEntity();
            entity.initialize(request.applicationKey(), request.name(), request.basePackage(), receivedAt);
            applications.saveAndFlush(entity);
        } else if (entity.getBasePackage() != null && request.basePackage() != null
                && !entity.getBasePackage().equals(request.basePackage())) {
            throw new IntegrationException(IntegrationErrorCode.IDENTITY_CONFLICT);
        }
        IntegratedInstanceEntity instance = instances.findByApplicationIdAndInstanceId(entity.getId(), request.instanceId())
                .orElseGet(IntegratedInstanceEntity::new);
        if (instance.getInstanceId() != null && (instance.getBootTime().toEpochMilli() != request.bootTime().toEpochMilli()
                || !instance.getAdvertisedBaseUrl().equals(request.advertisedBaseUrl()))) {
            throw new IntegrationException(IntegrationErrorCode.INSTANCE_CONFLICT);
        }
        if (instance.getInstanceId() == null && instances.count() >= 200) throw new IntegrationException(IntegrationErrorCode.APPLICATION_LIMIT);
        String caps = String.join(",", request.capabilities());
        if (caps.length() > 2048) throw new IntegrationException(IntegrationErrorCode.INVALID_REQUEST);
        instance.update(entity, request.instanceId(), request.bootTime(), request.advertisedBaseUrl(),
                request.protocolVersion(), caps, receivedAt);
        instances.save(instance);
        return toModel(entity, startedAt);
    }

    @Override
    public void heartbeat(String key, UUID instanceId, Instant bootTime, String url,
                          String protocol, Instant receivedAt) {
        IntegratedApplicationEntity app = applications.findByApplicationKey(key)
                .orElseThrow(() -> new IntegrationException(IntegrationErrorCode.IDENTITY_CONFLICT));
        IntegratedInstanceEntity instance = instances.findByApplicationIdAndInstanceId(app.getId(), instanceId)
                .orElseThrow(() -> new IntegrationException(IntegrationErrorCode.INSTANCE_CONFLICT));
        if (instance.getBootTime().toEpochMilli() != bootTime.toEpochMilli() || !instance.getAdvertisedBaseUrl().equals(url)) {
            throw new IntegrationException(IntegrationErrorCode.INSTANCE_CONFLICT);
        }
        instance.update(app, instanceId, bootTime, url, protocol, instance.getCapabilities(), receivedAt);
        instances.save(instance);
    }

    private IntegratedApplication toModel(IntegratedApplicationEntity entity, Instant startedAt) {
        List<IntegrationInstance> entries = instances.findByApplicationId(entity.getId()).stream().map(instance -> {
            boolean connected = !instance.getLastReceivedAt().isBefore(startedAt)
                    && instance.getLastReceivedAt().plusSeconds(30).isAfter(clock.instant());
            return new IntegrationInstance(entity.getId(), instance.getInstanceId(), instance.getBootTime(),
                    instance.getAdvertisedBaseUrl(), instance.getProtocolVersion(),
                    Arrays.stream(instance.getCapabilities().split(",")).filter(value -> !value.isBlank()).toList(),
                    instance.getLastReceivedAt(), connected, !entity.isEnabled() ? "DISABLED"
                    : connected ? "CONNECTED" : "OFFLINE");
        }).toList();
        String state = entity.getBasePackage() == null ? "CONFIGURATION_REQUIRED" : !entity.isEnabled() ? "DISABLED"
                : entries.stream().anyMatch(IntegrationInstance::connected) ? "CONNECTED"
                : entries.isEmpty() ? "WAITING" : "OFFLINE";
        return new IntegratedApplication(entity.getId(), entity.getApplicationKey(), entity.getName(),
                entity.getBasePackage(), entity.getParserId(), entity.isEnabled(), entity.getVersion(),
                entity.getCreatedAt(), entity.getUpdatedAt(), entries, state);
    }
}
