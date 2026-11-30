package dev.logcontext.starter;

import dev.logcontext.protocol.EventBatchResponse;
import dev.logcontext.protocol.EventSnapshot;
import dev.logcontext.protocol.ProtocolV1;
import java.util.ArrayList;
import java.util.List;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/** In-memory, bounded, sanitized-only event history for one application context. */
public final class EventBuffer {
    private final UUID instanceId;
    private final int maxEvents;
    private final long maxBytes;
    private final NavigableMap<Long, StoredEvent> events = new TreeMap<>();
    private final AtomicLong sequence = new AtomicLong();
    private long bytes;
    private long dropped;
    private long evictedThrough;

    public EventBuffer(UUID instanceId, int maxEvents, long maxBytes) {
        if (maxEvents < 1 || maxEvents > 1000 || maxBytes < 1024 || maxBytes > 8L * 1024 * 1024) {
            throw new IllegalArgumentException("Invalid event buffer bounds");
        }
        this.instanceId = instanceId;
        this.maxEvents = maxEvents;
        this.maxBytes = maxBytes;
    }

    public long nextSequence() { return sequence.incrementAndGet(); }

    public synchronized void add(EventSnapshot event) {
        boolean detailed = ProtocolV1.DETAILED_POLICY.equals(event.policyVersion())
                && event.logger() != null && event.message() != null;
        boolean historical = ProtocolV1.CONSERVATIVE_POLICY.equals(event.policyVersion())
                && "[SUPPRESSED:LOGGER]".equals(event.logger()) && "[SUPPRESSED:MESSAGE]".equals(event.message());
        if ((!detailed && !historical)
                || event.flags().stream().anyMatch(flag -> !flag.matches("[A-Z_]{1,64}"))) {
            throw new IllegalArgumentException("Event not conservatively sanitized");
        }
        int size = ProtocolJson.bytes(event).length;
        if (!instanceId.equals(event.instanceId())) throw new IllegalArgumentException("Wrong event instance");
        if (event.sequence() > sequence.get() || events.containsKey(event.sequence())) {
            throw new IllegalArgumentException("Invalid event sequence");
        }
        if (event.sequence() <= evictedThrough) {
            dropped++;
            return;
        }
        if (size > maxBytes || size > ProtocolV1.MAX_EVENT_BYTES) {
            dropped++;
            return;
        }
        while (!events.isEmpty() && (events.size() >= maxEvents || bytes + size > maxBytes)) {
            StoredEvent removed = events.pollFirstEntry().getValue();
            evictedThrough = Math.max(evictedThrough, removed.event().sequence());
            bytes -= removed.bytes();
            dropped++;
        }
        events.put(event.sequence(), new StoredEvent(event, size));
        bytes += size;
    }

    public synchronized EventBatchResponse batch(UUID applicationId, long after, int limit, UUID requestedInstance) {
        if (requestedInstance != null && !instanceId.equals(requestedInstance)) {
            throw new StaleInstanceException();
        }
        if (after < 0 || after > sequence.get() || limit < 1 || limit > ProtocolV1.MAX_BATCH_SIZE) {
            throw new IllegalArgumentException("Invalid cursor or limit");
        }
        long oldest = events.isEmpty() ? 0 : events.firstKey();
        long latest = sequence.get();
        boolean gap = oldest > 0 ? after < oldest - 1 : after < latest;
        List<EventSnapshot> selected = new ArrayList<>();
        long expectedSequence = after + 1;
        for (StoredEvent stored : events.tailMap(after, false).values()) {
            EventSnapshot event = stored.event();
            if (event.sequence() != expectedSequence) gap = true;
            expectedSequence = event.sequence() + 1;
            if (!applicationId.equals(event.applicationId())) throw new IllegalArgumentException("Wrong application identity");
            selected.add(event);
            EventBatchResponse candidate = new EventBatchResponse(ProtocolV1.SCHEMA_VERSION, applicationId,
                    instanceId, selected, oldest, latest, event.sequence(), gap);
            if (ProtocolJson.bytes(candidate).length > ProtocolV1.MAX_HTTP_BODY_BYTES) {
                selected.removeLast();
                break;
            }
            if (selected.size() >= limit) break;
        }
        long cursor = selected.isEmpty() ? after : selected.get(selected.size() - 1).sequence();
        if (selected.isEmpty() && after < latest) gap = true;
        return new EventBatchResponse(ProtocolV1.SCHEMA_VERSION, applicationId, instanceId, selected,
                oldest, latest, cursor, gap);
    }

    public synchronized long droppedCount() { return dropped; }
    public synchronized long byteCount() { return bytes; }
    public UUID instanceId() { return instanceId; }

    private record StoredEvent(EventSnapshot event, int bytes) { }

    public static final class StaleInstanceException extends RuntimeException { }
}
