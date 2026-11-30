package dev.logcontext.monitor.core.port;

import dev.logcontext.monitor.core.model.MonitoredApplication;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistência de metadados; a implementação concreta não atravessa a fronteira do core. */
public interface MonitoredApplicationRepository {
    default void lockCapacity() { }
    List<MonitoredApplication> findAll();

    Optional<MonitoredApplication> findById(UUID id);

    long count();

    long countEnabled();

    MonitoredApplication save(MonitoredApplication application);
}
