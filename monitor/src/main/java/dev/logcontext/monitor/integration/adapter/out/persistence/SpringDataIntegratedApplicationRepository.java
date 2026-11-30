package dev.logcontext.monitor.integration.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface SpringDataIntegratedApplicationRepository extends JpaRepository<IntegratedApplicationEntity, UUID> {
    Optional<IntegratedApplicationEntity> findByApplicationKey(String key);
    long countByEnabledTrue();
}
