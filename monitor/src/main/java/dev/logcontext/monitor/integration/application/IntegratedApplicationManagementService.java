package dev.logcontext.monitor.integration.application;

import dev.logcontext.monitor.application.target.TargetApplicationException;
import dev.logcontext.monitor.application.target.TargetErrorCode;
import dev.logcontext.monitor.core.model.ApplicationValidation;
import dev.logcontext.monitor.core.model.MonitoredApplication;
import dev.logcontext.monitor.core.port.MonitoredApplicationRepository;
import dev.logcontext.monitor.integration.model.IntegratedApplication;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Human configuration use cases; web adapters never receive persistence entities. */
@Service
@Transactional
public class IntegratedApplicationManagementService {
    private final IntegrationApplicationRepository repository;
    private final MonitoredApplicationRepository fileApplications;
    private final Clock clock;
    private final Instant monitorStartedAt;

    public IntegratedApplicationManagementService(IntegrationApplicationRepository repository,
                                                 MonitoredApplicationRepository fileApplications, Clock clock) {
        this.repository = repository;
        this.fileApplications = fileApplications;
        this.clock = clock;
        this.monitorStartedAt = clock.instant();
    }

    @Transactional(readOnly = true)
    public IntegratedApplication find(UUID id) {
        return repository.findById(id, monitorStartedAt)
                .orElseThrow(() -> new TargetApplicationException(TargetErrorCode.APPLICATION_NOT_FOUND));
    }

    public void edit(UUID id, String name, String basePackage, long expectedVersion) {
        if (!ApplicationValidation.isValidName(name)) throw new TargetApplicationException(TargetErrorCode.INVALID_NAME);
        if (!ApplicationValidation.isValidBasePackage(basePackage)) {
            throw new TargetApplicationException(TargetErrorCode.INVALID_BASE_PACKAGE);
        }
        IntegratedApplication current = find(id);
        checkVersion(current, expectedVersion);
        if (current.enabled()) throw new TargetApplicationException(TargetErrorCode.INGESTION_ACTIVE);
        try {
            repository.edit(id, name, basePackage, expectedVersion, clock.instant());
        } catch (OptimisticLockingFailureException conflict) {
            throw new TargetApplicationException(TargetErrorCode.VERSION_CONFLICT);
        }
    }

    @Transactional(isolation = Isolation.SERIALIZABLE)
    public void setEnabled(UUID id, boolean enabled, long expectedVersion) {
        repository.lockCapacity();
        IntegratedApplication current = find(id);
        checkVersion(current, expectedVersion);
        if (enabled && !current.enabled()
                && fileApplications.countEnabled() >= MonitoredApplication.MAX_ENABLED_APPLICATIONS) {
            throw new TargetApplicationException(TargetErrorCode.ENABLED_LIMIT_REACHED);
        }
        if (current.enabled() == enabled) return;
        try {
            repository.setEnabled(id, enabled, expectedVersion, clock.instant());
        } catch (OptimisticLockingFailureException conflict) {
            throw new TargetApplicationException(TargetErrorCode.VERSION_CONFLICT);
        }
    }

    private void checkVersion(IntegratedApplication current, long expectedVersion) {
        if (expectedVersion < 0 || current.version() != expectedVersion) {
            throw new TargetApplicationException(TargetErrorCode.VERSION_CONFLICT);
        }
    }
}
