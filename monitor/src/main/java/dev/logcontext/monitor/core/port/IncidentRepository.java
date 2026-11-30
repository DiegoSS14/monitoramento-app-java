package dev.logcontext.monitor.core.port;

import dev.logcontext.monitor.core.model.Incident;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Sanitized, framework-independent history for subsequent modules. */
public interface IncidentRepository {
    Optional<Incident> findById(UUID id);
    List<Incident> findRecent(UUID applicationId, int limit);
}
