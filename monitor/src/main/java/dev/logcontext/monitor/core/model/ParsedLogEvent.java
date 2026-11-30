package dev.logcontext.monitor.core.model;

import java.time.Instant;
import java.util.List;
import java.util.Set;

/** Transient event assembled by a parser (FILES) or mapped from the structured starter protocol. */
public record ParsedLogEvent(EventOrigin origin, SourcePosition position, LogSeverity severity, Instant timestamp,
                             Instant ingestionTime, String message, String stackTraceText, String logger, String thread,
                             List<ExceptionCause> causes, StackFrame applicationFrame, Set<String> flags,
                             StarterEventPosition starterPosition) {
    public ParsedLogEvent(EventOrigin origin, SourcePosition position, LogSeverity severity, Instant timestamp,
                          Instant ingestionTime, String message, String stackTraceText, String logger, String thread,
                          List<ExceptionCause> causes, StackFrame applicationFrame, Set<String> flags) {
        this(origin, position, severity, timestamp, ingestionTime, message, stackTraceText, logger, thread,
                causes, applicationFrame, flags, null);
    }
    public ParsedLogEvent {
        causes = List.copyOf(causes == null ? List.of() : causes);
        flags = Set.copyOf(flags == null ? Set.of() : flags);
    }
    public ExceptionCause rootCause() {
        return causes.isEmpty() ? null : causes.getLast();
    }
}
