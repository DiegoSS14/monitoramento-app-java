package dev.logcontext.monitor.application.ingestion;

import dev.logcontext.monitor.core.model.*;
import dev.logcontext.monitor.core.port.SensitiveDataSanitizer;
import dev.logcontext.protocol.SensitiveTextSanitizer;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import javax.lang.model.SourceVersion;

/** Detailed M4 policy; text rules are shared with the starter through logcontext-protocol. */
@Component
public final class ConservativeSanitizer implements SensitiveDataSanitizer {
    public static final String POLICY_ID = "rule-based";
    public static final String POLICY_VERSION = "detailed-v1";
    private static final String INVALID = "<invalid>";
    private static final Set<String> ALLOWED_FLAGS = Set.of("TRUNCATED", "IDLE_FLUSH", "INVALID_UTF8", "INVALID_HEADER",
            "UNKNOWN_HEADER", "UNKNOWN_STRUCTURE", "SANITIZATION_FAILED", "STRUCTURE_SUPPRESSED",
            "TIMESTAMP_FALLBACK", "STARTER_STRUCTURED", "ORPHAN_CONTINUATION", "SOURCE_GAP",
            "CAPTURE_FAILED", "SUPPRESSED_CAUSE_OMITTED", "INVALID_STRUCTURE");
    private final SensitiveTextSanitizer textSanitizer = new SensitiveTextSanitizer();

    @Override
    public SanitizedLogEvent sanitize(ParsedLogEvent event) {
        if (event == null) throw new IllegalArgumentException("Invalid sanitization input");
        try {
            Set<String> flags = new LinkedHashSet<>(safeFlags(event.flags()));
            Set<String> reasons = new LinkedHashSet<>();
            String message = event.origin() == EventOrigin.STARTER && event.message() == null
                    ? null : safeText(event.message(), 8192);
            String logger = safeText(event.logger(), 128);
            String thread = safeText(event.thread(), 256);
            String stackText = event.origin() == EventOrigin.FILES ? safeText(event.stackTraceText(), 256 * 1024) : null;
            // FILES stack trace is parsed into structural causes; its original text is never exported.
            if (event.stackTraceText() != null && event.origin() == EventOrigin.FILES)
                reasons.add("STACKTRACE_STRUCTURAL_ONLY");
            if (event.message() == null) reasons.add("MESSAGE_UNAVAILABLE");
            if (event.logger() == null) reasons.add("LOGGER_UNAVAILABLE");
            reasons.add("THREAD_SUPPRESSED");
            reasons.add("SOURCE_NAME_SUPPRESSED");
            int[] causeBudget = {32};
            List<SanitizedLogEvent.SanitizedCause> causes = sanitizeCauses(event.causes(), 0, causeBudget);
            String root = event.rootCause() == null ? null : safeClass(event.rootCause().exceptionClass());
            StackFrame frame = event.applicationFrame();
            String frameClass = frame == null ? null : safeClass(frame.declaringClass());
            String frameMethod = frame == null ? null : safeMethod(frame.methodName());
            if (frame != null && (INVALID.equals(frameClass) || INVALID.equals(frameMethod))) {
                frameClass = null; frameMethod = null; flags.add("STRUCTURE_SUPPRESSED");
            }
            if (event.origin() == null || event.severity() == null || event.ingestionTime() == null
                    || (event.origin() == EventOrigin.FILES && event.position() == null)
                    || (event.origin() == EventOrigin.STARTER && event.starterPosition() == null)) {
                return suppressedFailure(event);
            }
            if (event.origin() == EventOrigin.STARTER && event.flags().contains("SANITIZATION_FAILED"))
                return suppressedFailure(event);
            // The M3 DTO intentionally has no fields for message/logger/thread/stack, so detailed
            // free-form text remains unavailable to storage/context. The protocol's shared policy
            // is still applied before STARTER data enters the monitor; this pass validates structure.
            return new SanitizedLogEvent(event.origin(), event.position(), event.severity(), event.timestamp(),
                    event.ingestionTime(), root, causes, frameClass, frameMethod, flags, POLICY_ID,
                    POLICY_VERSION, reasons, event.starterPosition(), message, logger, thread, stackText);
        } catch (RuntimeException failure) {
            // Never include the event, exception message, or any original text in an error or fallback.
            return suppressedFailure(event);
        }
    }

    private String safeText(String value, int max) {
        if (value == null) return null;
        if (value.length() > max) throw new IllegalArgumentException("Text exceeds sanitization bounds");
        if (max == 128) return textSanitizer.sanitizeLogger(value);
        return textSanitizer.sanitizeBoundedText(value, max);
    }

    private SanitizedLogEvent suppressedFailure(ParsedLogEvent event) {
        Set<String> flags = new LinkedHashSet<>(); flags.add("SANITIZATION_FAILED");
        EventOrigin origin = event == null || event.origin() == null ? EventOrigin.FILES : event.origin();
        SourcePosition position = event == null ? null : event.position();
        StarterEventPosition starter = event == null ? null : event.starterPosition();
        if (origin == EventOrigin.FILES && position == null) {
            // An invalid file event cannot cross the persistence boundary without a safe position.
            throw new IllegalArgumentException("Sanitization failed closed");
        }
        if (origin == EventOrigin.STARTER && starter == null) throw new IllegalArgumentException("Sanitization failed closed");
        return new SanitizedLogEvent(origin, position, LogSeverity.UNKNOWN, null,
                event == null || event.ingestionTime() == null ? java.time.Instant.EPOCH : event.ingestionTime(),
                null, List.of(), null, null, flags, POLICY_ID, POLICY_VERSION,
                Set.of("ALL_FIELDS_SUPPRESSED", "SANITIZATION_FAILED"), starter);
    }

    private List<SanitizedLogEvent.SanitizedCause> sanitizeCauses(List<ExceptionCause> source, int depth, int[] budget) {
        if (source == null || depth > 32 || budget[0] <= 0) return List.of();
        List<SanitizedLogEvent.SanitizedCause> result = new ArrayList<>(Math.min(source.size(), 32));
        for (ExceptionCause cause : source) {
            if (cause == null || budget[0] <= 0) break;
            budget[0]--;
            List<SanitizedLogEvent.SanitizedFrame> frames = new ArrayList<>(Math.min(cause.frames().size(), 256));
            for (StackFrame frame : cause.frames()) {
                if (frames.size() >= 256) break;
                String className = frame == null ? INVALID : safeClass(frame.declaringClass());
                String method = frame == null ? INVALID : safeMethod(frame.methodName());
                if (!INVALID.equals(className) && !INVALID.equals(method))
                    frames.add(new SanitizedLogEvent.SanitizedFrame(className, method));
            }
            String exceptionClass = safeClass(cause.exceptionClass());
            if (!INVALID.equals(exceptionClass)) result.add(new SanitizedLogEvent.SanitizedCause(exceptionClass, frames,
                    cause.truncated(), sanitizeCauses(cause.suppressed(), depth + 1, budget)));
        }
        return List.copyOf(result);
    }

    private static Set<String> safeFlags(Set<String> source) {
        Set<String> result = new LinkedHashSet<>();
        if (source == null) return result;
        for (String flag : source) {
            if (ALLOWED_FLAGS.contains(flag) && result.size() < 32) result.add(flag);
        }
        return result;
    }

    private static String safeClass(String value) {
        if (value == null || value.length() > 512) return INVALID;
        String[] parts = value.split("\\.", -1);
        if (parts.length < 2) return INVALID;
        for (String part : parts) {
            String[] nested = part.split("\\$", -1);
            for (String name : nested) if (!identifier(name) && !name.matches("[0-9]+")) return INVALID;
        }
        return value;
    }

    private static String safeMethod(String value) {
        return "<init>".equals(value) || "<clinit>".equals(value) || identifier(value) ? value : INVALID;
    }

    private static boolean identifier(String value) {
        if (value == null || value.isEmpty() || SourceVersion.isKeyword(value)) return false;
        int first = value.codePointAt(0);
        if (!Character.isJavaIdentifierStart(first)) return false;
        for (int offset = Character.charCount(first); offset < value.length();) {
            int cp = value.codePointAt(offset);
            if (!Character.isJavaIdentifierPart(cp)) return false;
            offset += Character.charCount(cp);
        }
        return true;
    }
}
