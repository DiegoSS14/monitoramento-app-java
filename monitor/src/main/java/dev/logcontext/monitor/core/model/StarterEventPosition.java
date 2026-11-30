package dev.logcontext.monitor.core.model;

import java.util.Objects;
import java.util.UUID;

/** Replay identity from protocol v1; never converted to a text-log byte position. */
public record StarterEventPosition(UUID applicationId, UUID instanceId, long sequence) {
    public StarterEventPosition {
        Objects.requireNonNull(applicationId); Objects.requireNonNull(instanceId);
        if (sequence < 1) throw new IllegalArgumentException("Invalid starter sequence");
    }
}
