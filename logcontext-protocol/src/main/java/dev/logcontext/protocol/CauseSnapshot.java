package dev.logcontext.protocol;

import java.util.List;
import java.util.Objects;

public record CauseSnapshot(String exceptionClass, List<FrameSnapshot> frames, boolean truncated,
                            List<CauseSnapshot> suppressed) {
    public CauseSnapshot(String exceptionClass, List<FrameSnapshot> frames, boolean truncated) {
        this(exceptionClass, frames, truncated, List.of());
    }
    public CauseSnapshot {
        Objects.requireNonNull(exceptionClass, "exceptionClass");
        if (exceptionClass.length() > 512
                || !exceptionClass.matches("[\\p{javaJavaIdentifierStart}][\\p{javaJavaIdentifierPart}]*(?:\\.[\\p{javaJavaIdentifierStart}][\\p{javaJavaIdentifierPart}]*)+")) {
            throw new IllegalArgumentException("Invalid structural exception class");
        }
        frames = List.copyOf(Objects.requireNonNull(frames, "frames"));
        suppressed = List.copyOf(Objects.requireNonNull(suppressed, "suppressed"));
        if (suppressed.size() > ProtocolV1.MAX_CAUSES) throw new IllegalArgumentException("Too many suppressed causes");
        if (frames.size() > ProtocolV1.MAX_FRAMES_PER_CAUSE) throw new IllegalArgumentException("Too many frames");
    }
}
