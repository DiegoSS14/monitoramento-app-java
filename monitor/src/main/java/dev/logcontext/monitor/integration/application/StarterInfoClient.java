package dev.logcontext.monitor.integration.application;

import dev.logcontext.protocol.EventBatchResponse;
import dev.logcontext.protocol.InfoResponse;
import dev.logcontext.protocol.ProtocolV1;

import java.util.UUID;

public interface StarterInfoClient {
    InfoResponse info(String advertisedBaseUrl);
    EventBatchResponse events(String advertisedBaseUrl, UUID instanceId, long after, int limit);

    /** Bootstrap compatibility only: a nonzero cursor always requires its original boot identity. */
    default EventBatchResponse events(String advertisedBaseUrl, long after, int limit) {
        if (after != 0) throw new IllegalArgumentException("Starter cursor requires instance identity");
        InfoResponse discovered = info(advertisedBaseUrl);
        EventBatchResponse batch = events(advertisedBaseUrl, discovered.instanceId(), after, limit);
        validateBatch(discovered.applicationId(), discovered.instanceId(), after, limit, batch);
        return batch;
    }

    /** Validate the complete bounded page before any checkpoint or occurrence can be written. */
    static void validateBatch(UUID applicationId, UUID instanceId, long after, int limit, EventBatchResponse batch) {
        if (applicationId == null || instanceId == null || after < 0 || limit < 1 || limit > ProtocolV1.MAX_BATCH_SIZE
                || batch == null || !applicationId.equals(batch.applicationId()) || !instanceId.equals(batch.instanceId())
                || batch.events().size() > limit || batch.latestAvailable() < after
                || batch.oldestAvailable() > batch.latestAvailable()
                || (batch.events().isEmpty() && batch.latestAvailable() > after && !batch.gap())) {
            throw new IllegalArgumentException("Invalid starter batch");
        }
        long previous = after;
        for (var event : batch.events()) {
            if (!applicationId.equals(event.applicationId()) || !instanceId.equals(event.instanceId())
                    || event.sequence() <= previous || event.sequence() < batch.oldestAvailable()
                    || batch.oldestAvailable() == 0 || event.sequence() > batch.latestAvailable()
                    || (!batch.gap() && event.sequence() - previous != 1)) {
                throw new IllegalArgumentException("Invalid starter batch");
            }
            previous = event.sequence();
        }
        if (batch.nextCursor() != previous) throw new IllegalArgumentException("Invalid starter batch");
    }
}
