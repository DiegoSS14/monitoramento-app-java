package dev.logcontext.protocol;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

public record EventBatchResponse(int schemaVersion, UUID applicationId, UUID instanceId,
                                 List<EventSnapshot> events, long oldestAvailable,
                                 long latestAvailable, long nextCursor, boolean gap) {
    public EventBatchResponse {
        Objects.requireNonNull(applicationId, "applicationId");
        Objects.requireNonNull(instanceId, "instanceId");
        events = List.copyOf(Objects.requireNonNull(events, "events"));
        if (schemaVersion != ProtocolV1.SCHEMA_VERSION || events.size() > ProtocolV1.MAX_BATCH_SIZE
                || oldestAvailable < 0 || latestAvailable < 0 || nextCursor < 0) {
            throw new IllegalArgumentException("Batch outside protocol limits");
        }
    }
}
