package dev.logcontext.monitor.adapter.out.persistence;

import dev.logcontext.monitor.application.target.TargetApplicationException;
import dev.logcontext.monitor.application.target.TargetErrorCode;
import dev.logcontext.monitor.core.model.LogSource;
import dev.logcontext.monitor.core.model.MonitoredApplication;
import dev.logcontext.monitor.core.port.MonitoredApplicationRepository;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
@Transactional
public class MonitoredApplicationPersistenceAdapter implements MonitoredApplicationRepository {
    private final SpringDataMonitoredApplicationRepository applications;
    private final SpringDataLogSourceRepository sources;
    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    public MonitoredApplicationPersistenceAdapter(SpringDataMonitoredApplicationRepository applications,
                                                  SpringDataLogSourceRepository sources) {
        this.applications = applications;
        this.sources = sources;
    }

    @Override
    @Transactional(readOnly = true)
    public List<MonitoredApplication> findAll() {
        return applications.findAll().stream().map(this::toDomain).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<MonitoredApplication> findById(UUID id) {
        return applications.findById(id).map(this::toDomain);
    }

    @Override
    @Transactional(readOnly = true)
    public long count() { return applications.count() + jdbc.queryForObject("SELECT COUNT(*) FROM integrated_application", Long.class); }

    @Override
    @Transactional(readOnly = true)
    public long countEnabled() { return applications.countByEnabledTrue() + jdbc.queryForObject("SELECT COUNT(*) FROM integrated_application WHERE enabled=TRUE", Long.class); }

    @Override public void lockCapacity() {
        jdbc.queryForObject("SELECT marker FROM monitor_installation WHERE installation_key='baseline' FOR UPDATE", String.class);
    }

    @Override
    public MonitoredApplication save(MonitoredApplication application) {
        try {
            MonitoredApplicationEntity entity = applications.findById(application.id()).orElse(null);
            if (entity == null) {
                entity = new MonitoredApplicationEntity();
                entity.initialize(application.id(), application.name(), application.basePackage(), application.parserId(),
                        application.enabled(), application.createdAt(), application.updatedAt(),
                        application.configurationRevision());
                entity = applications.save(entity);
            } else {
                if (entity.getVersion() != application.version()) throw conflict();
                entity.update(application.name(), application.basePackage(), application.parserId(), application.enabled(),
                        application.updatedAt(), application.configurationRevision());
            }
            syncSources(entity, application.sources());
            applications.flush();
            return toDomain(entity);
        } catch (OptimisticLockingFailureException exception) {
            throw conflict();
        }
    }

    private void syncSources(MonitoredApplicationEntity application, List<LogSource> requested) {
        var existing = application.mutableSources();
        for (LogSourceEntity item : existing) {
            if (requested.stream().noneMatch(source -> source.id().equals(item.getId()))) {
                item.update(item.getInitialPosition(), item.getState(), false,
                        item.isConfigured() ? item.getRevision() + 1 : item.getRevision());
            }
        }
        for (LogSource source : requested) {
            LogSourceEntity item = existing.stream().filter(candidate -> candidate.getId().equals(source.id()))
                    .findFirst().orElse(null);
            if (item != null) {
                item.update(source.initialPosition(), source.state(), source.configured(), source.revision());
            }
            if (item == null) {
                item = new LogSourceEntity();
                item.initialize(source.id(), application, source.type(), source.rootId(), source.relativePath(),
                        source.initialPosition(), source.state(), source.configured(), source.revision());
                existing.add(item);
            }
        }
    }

    private MonitoredApplication toDomain(MonitoredApplicationEntity entity) {
        List<LogSource> sources = entity.getSources().stream().map(source -> new LogSource(source.getId(),
                entity.getId(), source.getType(), source.getRootId(), source.getRelativePath(), source.getInitialPosition(),
                source.getState(), source.isConfigured(), source.getRevision())).toList();
        return new MonitoredApplication(entity.getId(), entity.getName(), entity.getBasePackage(), entity.getParserId(),
                entity.isEnabled(), entity.getCreatedAt(), entity.getUpdatedAt(), entity.getVersion(),
                entity.getConfigurationRevision(), sources);
    }

    private TargetApplicationException conflict() {
        return new TargetApplicationException(TargetErrorCode.VERSION_CONFLICT);
    }
}
