package dev.logcontext.monitor.adapter.parser.java;

import dev.logcontext.monitor.core.incident.StructuralFingerprintV1;
import dev.logcontext.monitor.core.model.EventOrigin;
import dev.logcontext.monitor.core.model.ExceptionCause;
import dev.logcontext.monitor.core.model.LogSeverity;
import dev.logcontext.monitor.core.model.ParsedLogEvent;
import dev.logcontext.monitor.core.model.SourcePosition;
import dev.logcontext.monitor.core.model.StackFrame;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StructuralFingerprintV1Test {
    private static final UUID APP = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private final StructuralFingerprintV1 strategy = new StructuralFingerprintV1();

    @Test
    void structuralHashIgnoresMessageLineTimePathThreadAndStackText() {
        ParsedLogEvent first = event("secret-looking text one", "path-one", 11, "thread-a",
                List.of(new ExceptionCause("java.lang.IllegalStateException",
                        List.of(new StackFrame("example.orders.Service", "place", 11, false, false)), List.of(), false)),
                new StackFrame("example.orders.Service", "place", 11, false, false), LogSeverity.ERROR);
        ParsedLogEvent second = event("different secret-looking text", "another-path", 999, "thread-b",
                List.of(new ExceptionCause("java.lang.IllegalStateException",
                        List.of(new StackFrame("example.orders.Service", "place", 999, false, false)), List.of(), false)),
                new StackFrame("example.orders.Service", "place", 999, false, false), LogSeverity.ERROR);
        assertThat(strategy.fingerprint(APP, first).value()).isEqualTo(strategy.fingerprint(APP, second).value());
        assertThat(strategy.fingerprint(UUID.randomUUID(), first).value()).isNotEqualTo(strategy.fingerprint(APP, first).value());
    }

    @Test
    void usesRootFrameFallbackAndMarksLowConfidenceWithoutTarget() {
        ParsedLogEvent rootFallback = event("message", "opaque", 1, "thread",
                List.of(new ExceptionCause("example.CustomFailure",
                        List.of(new StackFrame("example.library.Handler", "invoke", 1, false, false)), List.of(), false)),
                null, LogSeverity.ERROR);
        assertThat(strategy.fingerprint(APP, rootFallback).lowConfidence()).isTrue();

        ParsedLogEvent loggerFallback = event("ignored", "opaque", 1, "thread", List.of(),
                null, LogSeverity.ERROR);
        assertThat(strategy.fingerprint(APP, loggerFallback).lowConfidence()).isTrue();
    }

    @Test
    void noExceptionFallbackIncludesLoggerSeverityAndOptionalFrame() {
        ParsedLogEvent event = event("message", "opaque", 1, "thread", List.of(),
                new StackFrame("example.orders.Service", "place", 1, false, false), LogSeverity.WARN);
        var baseline = strategy.fingerprint(APP, event);
        ParsedLogEvent changedLogger = event("message", "opaque", 1, "thread", List.of(),
                new StackFrame("example.orders.Service", "place", 1, false, false), LogSeverity.WARN, "other.Logger");
        ParsedLogEvent changedSeverity = event("message", "opaque", 1, "thread", List.of(),
                new StackFrame("example.orders.Service", "place", 1, false, false), LogSeverity.ERROR);
        assertThat(baseline.lowConfidence()).isTrue();
        assertThat(baseline.value()).isNotEqualTo(strategy.fingerprint(APP, changedLogger).value());
        assertThat(baseline.value()).isNotEqualTo(strategy.fingerprint(APP, changedSeverity).value());
    }

    @Test
    void exceptionWithoutAnyFrameUsesLoggerAndSeverityAlongsideRootClass() {
        ParsedLogEvent first = event("a", "x", 1, "t",
                List.of(new ExceptionCause("example.CustomFailure", List.of(), List.of(), false)),
                null, LogSeverity.ERROR);
        ParsedLogEvent changedSeverity = event("b", "y", 2, "u",
                List.of(new ExceptionCause("example.CustomFailure", List.of(), List.of(), false)),
                null, LogSeverity.WARN);
        ParsedLogEvent changedLogger = event("c", "z", 3, "v",
                List.of(new ExceptionCause("example.CustomFailure", List.of(), List.of(), false)),
                null, LogSeverity.ERROR, "other.Logger");

        assertThat(strategy.fingerprint(APP, first).value()).isNotEqualTo(strategy.fingerprint(APP, changedSeverity).value());
        assertThat(strategy.fingerprint(APP, first).value()).isNotEqualTo(strategy.fingerprint(APP, changedLogger).value());
        assertThat(strategy.fingerprint(APP, first).lowConfidence()).isTrue();
    }

    @Test
    void invalidStructuralFieldsCollapseToSentinelsAndInputsAreValidated() {
        ParsedLogEvent invalidA = event("x", "opaque", 1, "thread", List.of(), null, LogSeverity.ERROR, "not a logger!");
        ParsedLogEvent invalidB = event("y", "opaque", 2, "other", List.of(), null, LogSeverity.ERROR, "also invalid!");
        assertThat(strategy.fingerprint(APP, invalidA).value()).isEqualTo(strategy.fingerprint(APP, invalidB).value());
        assertThatThrownBy(() -> strategy.fingerprint(null, invalidA)).isInstanceOf(IllegalArgumentException.class);
        assertThat(strategy.version()).isEqualTo(1);
    }

    @Test
    void rootCauseWithoutFrameUsesValidatedLoggerSeverityAndRootClass() {
        ParsedLogEvent first = event("secret one", "opaque", 1, "thread",
                List.of(new ExceptionCause("example.CustomFailure", List.of(), List.of(), false)), null, LogSeverity.ERROR);
        ParsedLogEvent second = event("secret two", "other", 2, "different",
                List.of(new ExceptionCause("example.CustomFailure", List.of(), List.of(), false)), null, LogSeverity.ERROR);
        ParsedLogEvent changedLogger = event("secret three", "another", 3, "other",
                List.of(new ExceptionCause("example.CustomFailure", List.of(), List.of(), false)), null, LogSeverity.ERROR, "other.Logger");
        assertThat(strategy.fingerprint(APP, first).value()).isEqualTo(strategy.fingerprint(APP, second).value());
        assertThat(strategy.fingerprint(APP, first).value()).isNotEqualTo(strategy.fingerprint(APP, changedLogger).value());
    }

    @Test
    void skipsInvalidTargetAndChoosesFirstValidStructuralRootFrame() {
        ParsedLogEvent event = event("message", "opaque", 1, "thread",
                List.of(new ExceptionCause("example.CustomFailure", List.of(
                        new StackFrame("bad class", "invoke", 1, false, false),
                        new StackFrame("example.library.Handler", "invoke", 2, false, false)), List.of(), false)),
                new StackFrame("bad target", "not valid", 1, false, false), LogSeverity.ERROR);
        ParsedLogEvent explicitFallback = event("other", "other", 2, "other",
                List.of(new ExceptionCause("example.CustomFailure", List.of(
                        new StackFrame("example.library.Handler", "invoke", 99, false, false)), List.of(), false)),
                null, LogSeverity.WARN);

        assertThat(strategy.fingerprint(APP, event).value()).isEqualTo(strategy.fingerprint(APP, explicitFallback).value());
        assertThat(strategy.fingerprint(APP, event).lowConfidence()).isTrue();
    }

    @Test
    void exceptionFingerprintDoesNotDependOnLoggerOrSeverityWhenFrameIsPresent() {
        ParsedLogEvent first = event("message", "opaque", 1, "thread",
                List.of(new ExceptionCause("example.CustomFailure", List.of(
                        new StackFrame("example.library.Handler", "invoke", 2, false, false)), List.of(), false)),
                new StackFrame("example.library.Handler", "invoke", 2, false, false), LogSeverity.ERROR);
        ParsedLogEvent changedHeader = event("different", "other", 3, "other",
                List.of(new ExceptionCause("example.CustomFailure", List.of(
                        new StackFrame("example.library.Handler", "invoke", 20, false, false)), List.of(), false)),
                new StackFrame("example.library.Handler", "invoke", 20, false, false), LogSeverity.WARN, "other.Logger");

        assertThat(strategy.fingerprint(APP, first).value()).isEqualTo(strategy.fingerprint(APP, changedHeader).value());
        assertThat(strategy.fingerprint(APP, first).lowConfidence()).isFalse();
    }

    @Test
    void validatesNumericSegmentsAndAllowsOnlyInnerClassNumericSuffixes() {
        ParsedLogEvent invalidNumericPackage = event("a", "x", 1, "t",
                List.of(new ExceptionCause("example.123.Failure", List.of(
                        new StackFrame("example.123.Service", "call", 1, false, false)), List.of(), false)),
                null, LogSeverity.ERROR);
        ParsedLogEvent invalidOtherPackage = event("b", "y", 2, "u",
                List.of(new ExceptionCause("example.456.Failure", List.of(
                        new StackFrame("example.456.Service", "call", 2, false, false)), List.of(), false)),
                null, LogSeverity.ERROR);
        ParsedLogEvent anonymousClass = event("b", "y", 2, "u",
                List.of(new ExceptionCause("example.Failure", List.of(
                        new StackFrame("example.Service$1", "call", 2, false, false)), List.of(), false)),
                null, LogSeverity.ERROR);
        ParsedLogEvent namedClass = event("c", "z", 3, "v",
                List.of(new ExceptionCause("example.Failure", List.of(
                        new StackFrame("example.Service$Worker", "call", 3, false, false)), List.of(), false)),
                null, LogSeverity.ERROR);

        assertThat(strategy.fingerprint(APP, invalidNumericPackage).value())
                .isEqualTo(strategy.fingerprint(APP, invalidOtherPackage).value());
        assertThat(strategy.fingerprint(APP, anonymousClass).value())
                .isNotEqualTo(strategy.fingerprint(APP, namedClass).value());
    }

    private static ParsedLogEvent event(String message, String file, long line, String thread,
                                        List<ExceptionCause> causes, StackFrame appFrame, LogSeverity severity) {
        return event(message, file, line, thread, causes, appFrame, severity, "example.orders.Worker");
    }

    private static ParsedLogEvent event(String message, String file, long line, String thread,
                                        List<ExceptionCause> causes, StackFrame appFrame, LogSeverity severity, String logger) {
        return new ParsedLogEvent(EventOrigin.FILES,
                new SourcePosition(UUID.fromString("00000000-0000-0000-0000-000000000002"), 1,
                        file, 0, 0, 100), severity, Instant.parse("2026-01-01T00:00:00Z"),
                Instant.parse("2026-01-01T00:00:01Z"), message, "stack " + line, logger, thread,
                causes, appFrame, Set.of());
    }
}
