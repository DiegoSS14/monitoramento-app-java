package dev.logcontext.monitor.core.model;

import java.util.Objects;
import java.util.UUID;

public record LogSource(
        UUID id,
        UUID applicationId,
        SourceType type,
        String rootId,
        String relativePath,
        InitialPosition initialPosition,
        SourceState state,
        boolean configured,
        long revision) {

    public LogSource {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(applicationId, "applicationId");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(rootId, "rootId");
        Objects.requireNonNull(relativePath, "relativePath");
        Objects.requireNonNull(initialPosition, "initialPosition");
        Objects.requireNonNull(state, "state");
        if (revision < 1) {
            throw new IllegalArgumentException("A revisão da fonte deve ser positiva.");
        }
    }
}
