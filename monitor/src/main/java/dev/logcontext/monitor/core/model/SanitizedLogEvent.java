package dev.logcontext.monitor.core.model;

import java.time.Instant;
import java.util.List;
import java.util.Set;

/** Persistence-safe event: no message, stack text, logger, thread, filename or path. */
public record SanitizedLogEvent(EventOrigin origin, SourcePosition position, LogSeverity severity,
                                Instant timestamp, Instant ingestionTime, String rootExceptionClass,
                                List<SanitizedCause> causes, String applicationFrameClass,
                                String applicationFrameMethod, Set<String> flags, String policyId,
                                String policyVersion, Set<String> suppressionReasons,
                                StarterEventPosition starterPosition, String message, String logger,
                                String thread, String stackTraceText) {
    public SanitizedLogEvent(EventOrigin origin, SourcePosition position, LogSeverity severity, Instant timestamp,
                             Instant ingestionTime, String rootExceptionClass, List<SanitizedCause> causes,
                             String applicationFrameClass, String applicationFrameMethod, Set<String> flags,
                             String policyId, String policyVersion, Set<String> suppressionReasons) {
        this(origin, position, severity, timestamp, ingestionTime, rootExceptionClass, causes,
                applicationFrameClass, applicationFrameMethod, flags, policyId, policyVersion,
                suppressionReasons, null, null, null, null, null);
    }
    public SanitizedLogEvent(EventOrigin origin, SourcePosition position, LogSeverity severity, Instant timestamp,
                             Instant ingestionTime, String rootExceptionClass, List<SanitizedCause> causes,
                             String applicationFrameClass, String applicationFrameMethod, Set<String> flags,
                             String policyId, String policyVersion, Set<String> suppressionReasons,
                             StarterEventPosition starterPosition) {
        this(origin, position, severity, timestamp, ingestionTime, rootExceptionClass, causes,
                applicationFrameClass, applicationFrameMethod, flags, policyId, policyVersion,
                suppressionReasons, starterPosition, null, null, null, null);
    }
    public SanitizedLogEvent {
        causes = List.copyOf(causes == null ? List.of() : causes);
        flags = Set.copyOf(flags == null ? Set.of() : flags);
        suppressionReasons = Set.copyOf(suppressionReasons == null ? Set.of() : suppressionReasons);
    }
    public record SanitizedCause(String exceptionClass, List<SanitizedFrame> frames, boolean truncated,
                                 List<SanitizedCause> suppressed) {
        public SanitizedCause(String exceptionClass, List<SanitizedFrame> frames, boolean truncated) {
            this(exceptionClass, frames, truncated, List.of());
        }
        public SanitizedCause {
            frames = List.copyOf(frames == null ? List.of() : frames);
            suppressed = List.copyOf(suppressed == null ? List.of() : suppressed);
        }
    }
    public record SanitizedFrame(String declaringClass, String methodName) { }
}
