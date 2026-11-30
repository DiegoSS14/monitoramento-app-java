package dev.logcontext.protocol;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Sanitized event snapshot; free-form values are bounded and policy-versioned. */
public record EventSnapshot(
        int schemaVersion,
        UUID applicationId,
        UUID instanceId,
        long sequence,
        Instant occurredAt,
        Severity severity,
        String logger,
        String message,
        List<CauseSnapshot> causes,
        Set<String> flags,
        String policyVersion) {

    public EventSnapshot {
        Objects.requireNonNull(applicationId, "applicationId");
        Objects.requireNonNull(instanceId, "instanceId");
        Objects.requireNonNull(occurredAt, "occurredAt");
        Objects.requireNonNull(severity, "severity");
        logger = Objects.requireNonNull(logger, "logger");
        message = Objects.requireNonNull(message, "message");
        causes = List.copyOf(Objects.requireNonNull(causes, "causes"));
        flags = Set.copyOf(Objects.requireNonNull(flags, "flags"));
        Objects.requireNonNull(policyVersion, "policyVersion");
        if (schemaVersion != ProtocolV1.SCHEMA_VERSION || sequence < 1 || logger.length() > 128
                || message.length() > ProtocolV1.MAX_MESSAGE_CHARS || causes.size() > ProtocolV1.MAX_CAUSES
                || policyVersion.length() > 64 || flags.size() > 32
                || flags.stream().anyMatch(flag -> flag == null || flag.length() > 64)) {
            throw new IllegalArgumentException("Event outside protocol limits");
        }
        long bytes = 512L + 6L * (logger.length() + message.length() + policyVersion.length());
        for (CauseSnapshot cause : causes) {
            bytes += 128L + 6L * cause.exceptionClass().length();
            for (FrameSnapshot frame : cause.frames()) bytes += 128L + 6L * (frame.declaringClass().length() + frame.methodName().length());
            if (!cause.suppressed().isEmpty()) {
                java.util.ArrayDeque<CauseSnapshot> pending = new java.util.ArrayDeque<>(cause.suppressed());
                int count = 0;
                while (!pending.isEmpty()) {
                    if (++count > ProtocolV1.MAX_CAUSES) throw new IllegalArgumentException("Too many suppressed causes");
                    CauseSnapshot suppressed = pending.removeFirst();
                    bytes += 128L + 6L * suppressed.exceptionClass().length();
                    for (FrameSnapshot frame : suppressed.frames()) bytes += 128L + 6L * (frame.declaringClass().length() + frame.methodName().length());
                    pending.addAll(suppressed.suppressed());
                }
            }
        }
        for (String flag : flags) bytes += 16L + 6L * flag.length();
        if (bytes > ProtocolV1.MAX_EVENT_BYTES) throw new IllegalArgumentException("Event too large");
    }

    public int estimatedBytes() {
        long bytes = 256L + logger.getBytes(StandardCharsets.UTF_8).length
                + message.getBytes(StandardCharsets.UTF_8).length + policyVersion.length();
        for (CauseSnapshot cause : causes) {
            bytes += cause.exceptionClass().length() + 8L;
            for (FrameSnapshot frame : cause.frames()) bytes += frame.declaringClass().length() + frame.methodName().length() + 8L;
        }
        for (String flag : flags) bytes += flag.length() + 4L;
        return (int) Math.min(Integer.MAX_VALUE, bytes);
    }
}
