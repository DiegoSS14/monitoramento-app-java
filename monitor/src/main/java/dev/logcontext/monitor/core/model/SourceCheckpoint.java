package dev.logcontext.monitor.core.model;

import java.util.Objects;
import java.util.UUID;

/** Last safely committed boundary. It is advanced only in the ingestion transaction. */
public record SourceCheckpoint(UUID sourceId, long sourceRevision, String fileIdentity,
                              long generation, long byteOffset) {
    public SourceCheckpoint {
        Objects.requireNonNull(sourceId, "sourceId"); Objects.requireNonNull(fileIdentity, "fileIdentity");
        if (sourceRevision < 1 || generation < 0 || byteOffset < 0 || fileIdentity.isBlank() || fileIdentity.length() > 256)
            throw new IllegalArgumentException("Invalid checkpoint");
    }
    public static SourceCheckpoint after(SourcePosition position) {
        return new SourceCheckpoint(position.sourceId(), position.sourceRevision(), position.fileIdentity(),
                position.generation(), position.endOffset());
    }
}
