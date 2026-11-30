package dev.logcontext.monitor.core.model;

import java.util.Objects;
import java.util.UUID;

/** Opaque, complete byte interval consumed from one source generation. */
public record SourcePosition(UUID sourceId, long sourceRevision, String fileIdentity,
                             long generation, long startOffset, long endOffset) {
    public SourcePosition {
        Objects.requireNonNull(sourceId, "sourceId");
        Objects.requireNonNull(fileIdentity, "fileIdentity");
        if (sourceRevision < 1 || generation < 0 || startOffset < 0 || endOffset <= startOffset
                || fileIdentity.isBlank() || fileIdentity.length() > 256) throw new IllegalArgumentException("Invalid source position");
    }
}
