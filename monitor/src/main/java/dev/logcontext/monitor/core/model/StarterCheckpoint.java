package dev.logcontext.monitor.core.model;

import java.util.Objects;
import java.util.UUID;

/** Durable consumer cursor per integrated application instance. */
public record StarterCheckpoint(UUID applicationId, UUID instanceId, long sequence) {
    public StarterCheckpoint {
        Objects.requireNonNull(applicationId); Objects.requireNonNull(instanceId);
        if (sequence < 0) throw new IllegalArgumentException("Invalid starter checkpoint");
    }
}
