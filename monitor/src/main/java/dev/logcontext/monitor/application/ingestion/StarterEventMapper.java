package dev.logcontext.monitor.application.ingestion;

import dev.logcontext.monitor.core.model.*;
import dev.logcontext.protocol.CauseSnapshot;
import dev.logcontext.protocol.EventSnapshot;
import dev.logcontext.protocol.FrameSnapshot;
import dev.logcontext.protocol.ProtocolV1;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Maps already structured protocol snapshots directly; never serializes/reparses JSON as text. */
@Component
public final class StarterEventMapper {
    private final Clock clock;
    public StarterEventMapper(Clock clock) { this.clock = clock; }

    public ParsedLogEvent map(EventSnapshot snapshot) {
        return map(snapshot, false);
    }

    public ParsedLogEvent map(EventSnapshot snapshot, boolean gap) {
        if (snapshot == null || snapshot.schemaVersion() != ProtocolV1.SCHEMA_VERSION
                || !(ProtocolV1.DETAILED_POLICY.equals(snapshot.policyVersion())
                || ProtocolV1.CONSERVATIVE_POLICY.equals(snapshot.policyVersion())))
            throw new IllegalArgumentException("Invalid starter event");
        List<ExceptionCause> causes = new ArrayList<>();
        int count = 0;
        for (CauseSnapshot cause : snapshot.causes()) {
            if (++count > 32) break;
            causes.add(mapCause(cause, 32 - count));
        }
        Set<String> flags = new LinkedHashSet<>();
        for (String flag : snapshot.flags()) if (Set.of("TRUNCATED", "INVALID_UTF8", "UNKNOWN_STRUCTURE", "SANITIZATION_FAILED", "CAPTURE_FAILED", "INVALID_STRUCTURE", "SUPPRESSED_CAUSE_OMITTED").contains(flag)
                && flags.size() < 32) flags.add(flag);
        flags.add("STARTER_STRUCTURED");
        if (gap) flags.add("SOURCE_GAP");
        LogSeverity severity = switch (snapshot.severity()) {
            case TRACE -> LogSeverity.TRACE; case DEBUG -> LogSeverity.DEBUG; case INFO -> LogSeverity.INFO;
            case WARN -> LogSeverity.WARN; case ERROR -> LogSeverity.ERROR;
        };
        StarterEventPosition position = new StarterEventPosition(snapshot.applicationId(), snapshot.instanceId(), snapshot.sequence());
        return new ParsedLogEvent(EventOrigin.STARTER, null, severity, snapshot.occurredAt(), clock.instant(),
                snapshot.message(), null, snapshot.logger(), null, causes, null, flags, position);
    }

    private ExceptionCause mapCause(CauseSnapshot cause, int remainingBudget) {
        List<StackFrame> frames = cause.frames().stream().limit(256)
                .map(frame -> new StackFrame(frame.declaringClass(), frame.methodName(), null, false, false)).toList();
        List<ExceptionCause> suppressed = mapSuppressed(cause.suppressed(), remainingBudget);
        return new ExceptionCause(cause.exceptionClass(), frames, suppressed, cause.truncated());
    }

    private List<ExceptionCause> mapSuppressed(List<CauseSnapshot> input, int budget) {
        if (budget <= 0 || input.isEmpty()) return List.of();
        List<ExceptionCause> result = new ArrayList<>();
        for (CauseSnapshot cause : input) {
            if (result.size() >= budget) break;
            result.add(mapCause(cause, budget - result.size() - 1));
        }
        return List.copyOf(result);
    }
}
