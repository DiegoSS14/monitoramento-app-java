package dev.logcontext.monitor.adapter.parser.java;

import dev.logcontext.monitor.core.model.EventOrigin;
import dev.logcontext.monitor.core.model.LogLine;
import dev.logcontext.monitor.core.model.LogSeverity;
import dev.logcontext.monitor.core.model.ParsedLogEvent;
import dev.logcontext.monitor.core.port.LogEventParser.ParserContext;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JavaLogEventParserTest {
    private static final Instant NOW = Instant.parse("2099-01-02T03:05:00Z");

    @Test
    void buildsNestedAndSuppressedCausesAndExpandsSharedFramesWithoutUsingSimilarPackagesAsTarget() {
        JavaLogEventParser parser = new JavaLogEventParser();
        ParserContext context = context("example.app");
        parser.feed(line("2026-01-02T03:04:05.006Z ERROR [worker-1] example.app.Worker : java.lang.IllegalStateException: top", 0), context);
        parser.feed(line(" at example.app.Worker.run(Worker.java:12)", 1_000), context);
        parser.feed(line(" at example.application.Similar.call(Similar.java:44)", 2_000), context);
        parser.feed(line(" Suppressed: java.io.IOException: suppressed", 3_000), context);
        parser.feed(line(" at example.app.Worker.close(Worker.java:20)", 4_000), context);
        parser.feed(line(" ... 1 more", 5_000), context);
        parser.feed(line("Caused by: java.lang.IllegalArgumentException: nested", 6_000), context);
        parser.feed(line(" at example.wrapper.Service.execute(Service.java:70)", 7_000), context);
        parser.feed(line(" at example.app.OrderService.place(OrderService.java:91)", 8_000), context);
        parser.feed(line(" ... 1 more", 9_000), context);
        List<ParsedLogEvent> emitted = parser.feed(
                line("2026-01-02T03:04:06.006Z INFO [worker-1] example.app.Worker : next event", 10_000), context);

        assertThat(emitted).hasSize(1);
        ParsedLogEvent event = emitted.get(0);
        assertThat(event.origin()).isEqualTo(EventOrigin.FILES);
        assertThat(event.severity()).isEqualTo(LogSeverity.ERROR);
        assertThat(event.causes()).hasSize(2);
        assertThat(event.rootCause().exceptionClass()).isEqualTo("java.lang.IllegalArgumentException");
        assertThat(event.causes().get(0).suppressed()).hasSize(1);
        assertThat(event.causes().get(0).suppressed().get(0).frames()).hasSize(2);
        assertThat(event.rootCause().frames()).hasSize(3);
        assertThat(event.applicationFrame().declaringClass()).isEqualTo("example.app.OrderService");
        assertThat(event.applicationFrame().lineNumber()).isEqualTo(91);
        assertThat(event.stackTraceText()).contains("Suppressed:", "... 1 more");
        assertThat(parser.hasPendingEvent()).isTrue();
        ParsedLogEvent info = parser.feed(line("WARN next-header: boundary", 11_000), context).get(0);
        assertThat(info.severity()).isEqualTo(LogSeverity.INFO);
        assertThat(info.position().startOffset()).isEqualTo(10_000);
        assertThat(info.position().endOffset()).isEqualTo(10_072);
    }

    @Test
    void keepsSuppressedCausedByOutOfThePrimaryRootAndClosesInfoOnlyAtNextHeader() {
        JavaLogEventParser parser = new JavaLogEventParser();
        ParserContext context = context("example.app");
        parser.feed(line("ERROR example.app.Worker: java.lang.IllegalStateException: top", 0), context);
        parser.feed(line(" at example.app.Worker.run(Worker.java:12)", 100), context);
        parser.feed(line(" Suppressed: java.io.IOException: close failed", 200), context);
        parser.feed(line("  Caused by: java.lang.IllegalArgumentException: suppressed detail", 300), context);
        parser.feed(line("   at example.app.SuppressedWorker.close(SuppressedWorker.java:20)", 400), context);

        List<ParsedLogEvent> completed = parser.feed(line("INFO example.app.Worker: ready", 500), context);

        assertThat(completed).hasSize(1);
        assertThat(completed.get(0).rootCause().exceptionClass()).isEqualTo("java.lang.IllegalStateException");
        assertThat(completed.get(0).causes()).hasSize(1);
        assertThat(completed.get(0).causes().get(0).suppressed()).hasSize(1);
        assertThat(completed.get(0).causes().get(0).suppressed().get(0).suppressed())
                .extracting("exceptionClass").containsExactly("java.lang.IllegalArgumentException");
        assertThat(completed.get(0).applicationFrame().declaringClass()).isEqualTo("example.app.Worker");
        assertThat(parser.hasPendingEvent()).isTrue();

        List<ParsedLogEvent> next = parser.feed(line("WARN example.app.Worker: warning", 600), context);
        assertThat(next).hasSize(1);
        assertThat(next.get(0).severity()).isEqualTo(LogSeverity.INFO);
        assertThat(next.get(0).message()).isEqualTo("ready");
        assertThat(parser.hasPendingEvent()).isTrue();
    }

    @Test
    void flushesPendingEventAtTwoSecondIdleBoundary() {
        JavaLogEventParser parser = new JavaLogEventParser();
        Instant beforeFeed = Instant.now();
        parser.feed(line("INFO app.Worker: complete line", 0), context("example.app"));
        assertThat(parser.hasPendingEvent()).isTrue();
        assertThat(parser.flush(beforeFeed.plusMillis(1_999), Duration.ofSeconds(2), 1)).isEmpty();
        ParsedLogEvent flushed = parser.flush(beforeFeed.plusSeconds(3), Duration.ofSeconds(2), 1).get(0);
        assertThat(flushed.flags()).contains("IDLE_FLUSH");
        assertThat(flushed.position().endOffset()).isGreaterThan(flushed.position().startOffset());
    }

    @Test
    void parsesSyntheticNestedSuppressedFixture() throws Exception {
        JavaLogEventParser parser = new JavaLogEventParser();
        ParserContext context = context("example.app");
        List<ParsedLogEvent> events = new ArrayList<>();
        long offset = 0;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                getClass().getResourceAsStream("/fixtures/parser/nested-suppressed.log"), StandardCharsets.UTF_8))) {
            String text;
            while ((text = reader.readLine()) != null) {
                long end = offset + text.getBytes(StandardCharsets.UTF_8).length + 1;
                events.addAll(parser.feed(new LogLine(text, offset, end, false, false), context));
                offset = end;
            }
        }
        events.addAll(parser.flush(Instant.now().plusSeconds(1), Duration.ZERO, 2));
        assertThat(events).hasSize(2);
        assertThat(events.get(0).rootCause().exceptionClass()).isEqualTo("java.lang.IllegalArgumentException");
        assertThat(events.get(0).causes().get(0).suppressed()).hasSize(1);
        assertThat(events.get(1).severity()).isEqualTo(LogSeverity.INFO);
    }

    @Test
    void recognizesNativeAndUnknownSourceFramesAndInvalidHeadersSafely() {
        JavaLogEventParser parser = new JavaLogEventParser();
        ParserContext context = context("example.app");
        parser.feed(line("2026-01-02 03:04:05 ERROR 1 --- [main] example.app.Worker : java.lang.Error: bad", 0), context);
        parser.feed(line(" at example.app.Worker.nativeCall(Native Method)", 100), context);
        parser.feed(line(" at example.app.Worker.unknown(Unknown Source)", 160), context);
        ParsedLogEvent nativeEvent = parser.flush(NOW, Duration.ZERO, 1).get(0);
        assertThat(parser.feed(line("2026-99-99T03:04:05Z ERROR invalid timestamp", 220), context)).isEmpty();
        ParsedLogEvent idleInvalid = parser.flush(NOW, Duration.ZERO, 1).get(0);

        assertThat(nativeEvent.causes().get(0).frames()).anySatisfy(frame -> assertThat(frame.nativeMethod()).isTrue());
        assertThat(nativeEvent.causes().get(0).frames()).anySatisfy(frame -> assertThat(frame.unknownSource()).isTrue());
        assertThat(nativeEvent.flags()).contains("IDLE_FLUSH");
        assertThat(idleInvalid.flags()).contains("UNKNOWN_HEADER", "INVALID_HEADER", "IDLE_FLUSH");
        assertThat(idleInvalid.severity()).isEqualTo(LogSeverity.UNKNOWN);
    }

    @Test
    void acceptsUnknownSeverityOnlyWhenTheHeaderHasRecognizedStructure() {
        JavaLogEventParser parser = new JavaLogEventParser();
        ParserContext context = context("example.app");
        parser.feed(line("NOTICE example.app.Worker: java.lang.IllegalStateException: failed", 0), context);
        parser.feed(line(" at example.app.Worker.run(Worker.java:12)", 100), context);
        List<ParsedLogEvent> events = parser.feed(line("INFO next: header", 200), context);

        assertThat(events).hasSize(1);
        assertThat(events.get(0).severity()).isEqualTo(LogSeverity.UNKNOWN);
        assertThat(events.get(0).rootCause().exceptionClass()).isEqualTo("java.lang.IllegalStateException");
        assertThat(events.get(0).applicationFrame().declaringClass()).isEqualTo("example.app.Worker");
    }

    @Test
    void parsesSpringUnknownSeverityAndClosesItAtTheNextHeader() {
        JavaLogEventParser parser = new JavaLogEventParser();
        ParserContext context = context("example.app");
        parser.feed(line("2026-01-02 03:04:05 NOTICE 1 --- [main] example.app.Worker : java.lang.IllegalStateException: failed", 0), context);
        parser.feed(line(" at example.app.Worker.run(Worker.java:12)", 100), context);
        ParsedLogEvent event = parser.feed(line("ERROR example.app.Worker: following", 200), context).get(0);

        assertThat(event.severity()).isEqualTo(LogSeverity.UNKNOWN);
        assertThat(event.rootCause().exceptionClass()).isEqualTo("java.lang.IllegalStateException");
        assertThat(event.applicationFrame().declaringClass()).isEqualTo("example.app.Worker");
    }

    @Test
    void packagePrefixSimilarityDoesNotCountAsApplicationFrame() {
        JavaLogEventParser parser = new JavaLogEventParser();
        ParserContext context = context("example.app");
        parser.feed(line("ERROR example.app.Worker: java.lang.IllegalStateException: failed", 0), context);
        parser.feed(line(" at example.application.Similar.call(Similar.java:44)", 100), context);
        ParsedLogEvent event = parser.flush(Instant.now().plusSeconds(1), Duration.ZERO, 1).get(0);
        assertThat(event.applicationFrame()).isNull();
        assertThat(event.causes().get(0).frames()).hasSize(1);
    }

    @Test
    void boundsEventAndCauseFramesAndDrainsOverflowUntilNextHeader() {
        JavaLogEventParser parser = new JavaLogEventParser();
        ParserContext context = context("example.app");
        parser.feed(line("ERROR example.app.Worker: java.lang.IllegalStateException: start", 0), context);
        long offset = 100;
        for (int index = 0; index < 1_002; index++) {
            parser.feed(line("continuation", offset), context);
            offset += 20;
        }
        ParsedLogEvent event = parser.feed(line("INFO next: boundary", offset), context).get(0);
        assertThat(event.flags()).contains("TRUNCATED");
        assertThat(event.stackTraceText()).contains("[TRUNCATED]");
        assertThat(event.position().endOffset()).isEqualTo(offset - 8);
    }

    @Test
    void capsFramesPerCauseAndMainCausesAtTheirDocumentedBounds() {
        JavaLogEventParser frameParser = new JavaLogEventParser();
        ParserContext context = context("example.app");
        frameParser.feed(line("ERROR example.app.Worker: java.lang.IllegalStateException: start", 0), context);
        long offset = 200;
        for (int index = 0; index < 257; index++) {
            frameParser.feed(line(" at example.app.Worker.call(Worker.java:10)", offset), context);
            offset += 100;
        }
        ParsedLogEvent frameEvent = frameParser.flush(NOW, Duration.ZERO, 1).get(0);
        assertThat(frameEvent.causes().get(0).frames()).hasSize(256);
        assertThat(frameEvent.causes().get(0).truncated()).isTrue();
        assertThat(frameEvent.flags()).contains("TRUNCATED");

        JavaLogEventParser causeParser = new JavaLogEventParser();
        causeParser.feed(line("ERROR example.app.Worker: java.lang.IllegalStateException: start", 0), context);
        offset = 200;
        for (int index = 0; index < 32; index++) {
            causeParser.feed(line("Caused by: java.lang.IllegalArgumentException: nested", offset), context);
            offset += 100;
        }
        ParsedLogEvent causeEvent = causeParser.flush(NOW, Duration.ZERO, 1).get(0);
        assertThat(causeEvent.causes()).hasSize(32);
        assertThat(causeEvent.rootCause().exceptionClass()).isEqualTo("java.lang.IllegalArgumentException");
        assertThat(causeEvent.flags()).contains("TRUNCATED");
    }

    @Test
    void capsEventBytesAndAddsAStableTruncationMarker() {
        JavaLogEventParser parser = new JavaLogEventParser();
        ParserContext context = context("example.app");
        parser.feed(line("ERROR example.app.Worker: starting", 0), context);
        String oversized = "x".repeat(256 * 1024 + 5);
        parser.feed(new LogLine(oversized, 100, 100 + oversized.length(), false, false), context);
        ParsedLogEvent event = parser.feed(line("INFO next: boundary", 100 + oversized.length()), context).get(0);
        assertThat(event.flags()).contains("TRUNCATED");
        assertThat(event.stackTraceText()).contains("[TRUNCATED]");
        assertThat(event.stackTraceText().getBytes(StandardCharsets.UTF_8).length).isLessThan(256 * 1024);
    }

    @Test
    void validatesContextOffsetsAndFlushBounds() {
        JavaLogEventParser parser = new JavaLogEventParser();
        ParserContext context = context("example.app");
        assertThatThrownBy(() -> parser.feed(line("ERROR message", 0), context("example..app")))
                .isInstanceOf(IllegalArgumentException.class);
        parser.feed(line("ERROR message", 0), context);
        assertThatThrownBy(() -> parser.feed(line("INFO message", 0), context))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(parser.flush(NOW, Duration.ZERO, 0)).isEmpty();
        assertThat(parser.flush(Instant.now().minusSeconds(1), Duration.ofSeconds(1), 1)).isEmpty();
        assertThat(parser.flush(Instant.now().plusSeconds(1), Duration.ZERO, 1)).hasSize(1);
        assertThat(parser.flush(Instant.now().plusSeconds(1), Duration.ZERO, 1)).isEmpty();
    }

    @Test
    void unknownUnstructuredLinesAreMarkedAndEventsKeepCompleteByteInterval() {
        JavaLogEventParser parser = new JavaLogEventParser();
        ParserContext context = context("example.app");
        parser.feed(new LogLine("unrecognized header", 7, 29, true, false), context);
        ParsedLogEvent event = parser.flush(NOW, Duration.ZERO, 1).get(0);
        assertThat(event.severity()).isEqualTo(LogSeverity.UNKNOWN);
        assertThat(event.flags()).contains("INVALID_HEADER", "UNKNOWN_HEADER", "INVALID_UTF8", "IDLE_FLUSH");
        assertThat(event.position().startOffset()).isEqualTo(7);
        assertThat(event.position().endOffset()).isEqualTo(29);
    }

    @Test
    void resetStartsAnIndependentFileGeneration() {
        JavaLogEventParser parser = new JavaLogEventParser();
        ParserContext first = context("example.app");
        parser.feed(line("ERROR first: java.lang.Error: one", 0), first);
        parser.reset();
        ParserContext second = new ParserContext(first.applicationId(), UUID.randomUUID(), 2, "new-opaque-file", 1, "example.app");
        parser.feed(line("WARN second: second event", 0), second);
        ParsedLogEvent event = parser.flush(NOW, Duration.ZERO, 1).get(0);
        assertThat(event.severity()).isEqualTo(LogSeverity.WARN);
        assertThat(event.position().sourceRevision()).isEqualTo(2);
        assertThat(event.position().generation()).isEqualTo(1);
    }

    private static LogLine line(String text, long start) {
        return new LogLine(text, start, start + Math.max(1, text.length()), false, false);
    }

    private static ParserContext context(String basePackage) {
        return new ParserContext(UUID.fromString("00000000-0000-0000-0000-000000000001"),
                UUID.fromString("00000000-0000-0000-0000-000000000002"), 1, "opaque-file", 0, basePackage);
    }
}
