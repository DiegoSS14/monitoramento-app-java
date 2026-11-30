package dev.logcontext.protocol;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Protocol-wide sanitizer. The legacy overload remains conservative; the text overload is detailed-v1. */
public final class ConservativeEventSanitizer {
    private final SensitiveTextSanitizer textSanitizer = new SensitiveTextSanitizer();

    /** Historical source/wire behavior: all free-form values remain suppressed. */
    public EventSnapshot sanitize(UUID applicationId, UUID instanceId, long sequence, Instant occurredAt,
                                  Severity severity, List<CauseSnapshot> structuralCauses,
                                  Set<String> flags, boolean truncated) {
        return create(applicationId, instanceId, sequence, occurredAt, severity, structuralCauses, flags,
                truncated, "[SUPPRESSED:LOGGER]", "[SUPPRESSED:MESSAGE]", ProtocolV1.CONSERVATIVE_POLICY,
                ProtocolV1.CONSERVATIVE_POLICY);
    }

    /**
     * Sanitizes transient free-form values before producing a protocol snapshot.
     * Callers must discard logger/message after this call and must never persist or log them.
     */
    public EventSnapshot sanitize(UUID applicationId, UUID instanceId, long sequence, Instant occurredAt,
                                  Severity severity, String logger, String message,
                                  List<CauseSnapshot> structuralCauses, Set<String> flags, boolean truncated) {
        try {
            if (logger != null && logger.length() > 128
                    || message != null && message.length() > ProtocolV1.MAX_MESSAGE_CHARS) {
                return failed(applicationId, instanceId, sequence, occurredAt, severity, truncated,
                        ProtocolV1.DETAILED_POLICY, flags);
            }
            String safeLogger = textSanitizer.sanitizeLogger(logger);
            String safeMessage = textSanitizer.sanitizeMessage(message);
            return create(applicationId, instanceId, sequence, occurredAt, severity, structuralCauses, flags,
                    truncated, safeLogger, safeMessage, ProtocolV1.DETAILED_POLICY, ProtocolV1.DETAILED_POLICY);
        } catch (RuntimeException failure) {
            return failed(applicationId, instanceId, sequence, occurredAt, severity, truncated, ProtocolV1.DETAILED_POLICY, flags);
        }
    }

    private EventSnapshot create(UUID applicationId, UUID instanceId, long sequence, Instant occurredAt,
                                 Severity severity, List<CauseSnapshot> structuralCauses, Set<String> flags,
                                 boolean truncated, String logger, String message, String policy, String failurePolicy) {
        try {
            Set<String> safeFlags = safeFlags(flags, truncated);
            List<CauseSnapshot> causes = sanitizeCauses(structuralCauses);
            return new EventSnapshot(ProtocolV1.SCHEMA_VERSION, applicationId, instanceId, sequence,
                    occurredAt == null ? Instant.EPOCH : occurredAt,
                    severity == null ? Severity.ERROR : severity, logger, message, causes, safeFlags, policy);
        } catch (RuntimeException failure) {
            return failed(applicationId, instanceId, sequence, occurredAt, severity, truncated, failurePolicy, flags);
        }
    }

    private List<CauseSnapshot> sanitizeCauses(List<CauseSnapshot> source) {
        if (source == null) return List.of();
        if (source.size() > ProtocolV1.MAX_CAUSES) throw new IllegalArgumentException("Invalid structure");
        List<CauseSnapshot> result = new ArrayList<>(source.size());
        int[] count = {0};
        for (CauseSnapshot cause : source) result.add(copyCause(cause, count, 0));
        return List.copyOf(result);
    }

    private CauseSnapshot copyCause(CauseSnapshot cause, int[] count, int depth) {
        if (cause == null || depth > ProtocolV1.MAX_CAUSES || ++count[0] > ProtocolV1.MAX_CAUSES) {
            throw new IllegalArgumentException("Invalid structure");
        }
        List<CauseSnapshot> suppressed = new ArrayList<>();
        for (CauseSnapshot nested : cause.suppressed()) {
            suppressed.add(copyCause(nested, count, depth + 1));
        }
        if (cause.frames().size() > ProtocolV1.MAX_FRAMES_PER_CAUSE) throw new IllegalArgumentException("Invalid structure");
        return new CauseSnapshot(cause.exceptionClass(), List.copyOf(cause.frames()), cause.truncated(), suppressed);
    }

    private Set<String> safeFlags(Set<String> flags, boolean truncated) {
        Set<String> safe = flags == null ? new HashSet<>() : new HashSet<>(flags);
        if (safe.size() > 32 || safe.stream().anyMatch(flag -> flag == null || flag.length() > 64)) {
            throw new IllegalArgumentException("Invalid flags");
        }
        if (truncated) safe.add("TRUNCATED");
        return Set.copyOf(safe);
    }

    private EventSnapshot failed(UUID applicationId, UUID instanceId, long sequence, Instant occurredAt,
                                 Severity severity, boolean truncated, String policy, Set<String> sourceFlags) {
        java.util.HashSet<String> flags = new java.util.HashSet<>();
        if (sourceFlags != null) for (String flag : sourceFlags)
            if (flag != null && flag.matches("[A-Z_]{1,64}") && flags.size() < 30) flags.add(flag);
        flags.add("SANITIZATION_FAILED");
        if (truncated) flags.add("TRUNCATED");
        return new EventSnapshot(ProtocolV1.SCHEMA_VERSION, applicationId, instanceId, Math.max(1, sequence),
                occurredAt == null ? Instant.EPOCH : occurredAt, severity == null ? Severity.ERROR : severity,
                "[SUPPRESSED:LOGGER]", "[SUPPRESSED:MESSAGE]", List.of(), flags, policy);
    }
}
