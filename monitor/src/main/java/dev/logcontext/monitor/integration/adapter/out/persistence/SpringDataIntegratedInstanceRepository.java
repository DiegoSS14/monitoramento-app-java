package dev.logcontext.monitor.integration.adapter.out.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SpringDataIntegratedInstanceRepository extends JpaRepository<IntegratedInstanceEntity, IntegratedInstanceEntity.Key> {
    List<IntegratedInstanceEntity> findByApplicationId(UUID applicationId);
    Optional<IntegratedInstanceEntity> findByApplicationIdAndInstanceId(UUID applicationId, UUID instanceId);
}
