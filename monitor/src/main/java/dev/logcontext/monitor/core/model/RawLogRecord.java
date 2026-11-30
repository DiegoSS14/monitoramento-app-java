package dev.logcontext.monitor.core.model;

import java.util.List;
import java.util.Objects;

/** Transient parser input produced from a bounded set of complete lines. */
public record RawLogRecord(List<LogLine> lines, SourcePosition position, EventOrigin origin) {
    public RawLogRecord {
        lines = List.copyOf(Objects.requireNonNull(lines));
        Objects.requireNonNull(position); Objects.requireNonNull(origin);
    }
}
