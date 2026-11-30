package dev.logcontext.monitor.core.port;

import dev.logcontext.monitor.core.model.*;
import java.util.UUID;

/** Atomic idempotent write of sanitized event/occurrence/incident/checkpoint. */
public interface IngestionUnitOfWork {
    boolean available();
    IngestionResult commit(UUID applicationId, Fingerprint fingerprint, SanitizedLogEvent event,
                           String replayKey, SourceCheckpoint checkpoint);
    SourceCheckpoint advance(SourceCheckpoint checkpoint);
    SourceCheckpoint checkpoint(UUID sourceId, long sourceRevision, String fileIdentity, long generation);
    SourceCheckpoint latestCheckpoint(UUID sourceId, long sourceRevision, String fileIdentity);
    long ensureGeneration(UUID sourceId, long sourceRevision, String fileIdentity);
    IngestionResult commitStarter(UUID applicationId, Fingerprint fingerprint, SanitizedLogEvent event,
                                  StarterEventPosition position, StarterCheckpoint checkpoint, boolean createIncident);
    StarterCheckpoint advanceStarter(StarterCheckpoint checkpoint);
    StarterCheckpoint starterCheckpoint(UUID applicationId, UUID instanceId);
}
