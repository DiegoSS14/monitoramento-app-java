package dev.logcontext.monitor.adapter.out.persistence;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SpringDataMonitoredApplicationRepository extends JpaRepository<MonitoredApplicationEntity, UUID> {
    @Override
    @EntityGraph(attributePaths = "sources")
    List<MonitoredApplicationEntity> findAll();

    @Override
    @EntityGraph(attributePaths = "sources")
    Optional<MonitoredApplicationEntity> findById(UUID id);

    long countByEnabledTrue();
}
