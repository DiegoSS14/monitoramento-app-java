package dev.logcontext.starter;

import dev.logcontext.protocol.CauseSnapshot;
import dev.logcontext.protocol.FrameSnapshot;
import dev.logcontext.protocol.Severity;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.Appender;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.config.DefaultConfiguration;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.apache.logging.log4j.core.impl.Log4jLogEvent;
import org.apache.logging.log4j.core.impl.ThrowableProxy;
import org.apache.logging.log4j.message.SimpleMessage;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;

class Log4j2CaptureTest {
    @Test
    void reconfigurationNameCollisionPreservesApplicationAppenderAndCanRecover() {
        try (LoggerContext context = new LoggerContext("collision-reconfiguration")) {
            context.start(quietConfiguration());
            LogContextState state = new LogContextState("test", "dev.example", false);
            EventBuffer buffer = new EventBuffer(state.instanceId(), 10, 64 * 1024);
            try (Log4j2Capture capture = Log4j2Capture.install(context, buffer, state, "WARN")) {
                DefaultConfiguration collision = quietConfiguration();
                Appender applicationAppender = mock(Appender.class);
                when(applicationAppender.getName()).thenReturn("logcontext-capture");
                collision.addAppender(applicationAppender);
                collision.getRootLogger().addAppender(applicationAppender, Level.FATAL, null);
                context.setConfiguration(collision);
                assertThat((Appender) collision.getAppender("logcontext-capture")).isSameAs(applicationAppender);
                assertThat(collision.getRootLogger().getAppenders()).containsEntry("logcontext-capture", applicationAppender);
                assertThat(state.failureCount()).isGreaterThanOrEqualTo(1);
                context.setConfiguration(quietConfiguration());
                context.getLogger("dev.example.Service").error("recovered-capture");
                assertThat(buffer.batch(state.applicationId(), 0, 25, state.instanceId()).events())
                        .extracting(item -> item.message()).containsExactly("recovered-capture");
            }
            assertDetached(context.getConfiguration());
        }
    }

    @Test
    void concurrentCloseAndReconfigurationDoNotResurrectAttachments() throws Exception {
        try (LoggerContext context = new LoggerContext("concurrent-reconfiguration");
             var executor = Executors.newFixedThreadPool(2)) {
            context.start(quietConfiguration());
            LogContextState state = new LogContextState("test", "dev.example", false);
            EventBuffer buffer = new EventBuffer(state.instanceId(), 10, 64 * 1024);
            Log4j2Capture capture = Log4j2Capture.install(context, buffer, state, "WARN");
            CountDownLatch start = new CountDownLatch(1);
            var reconfiguration = executor.submit(() -> {
                start.await();
                for (int index = 0; index < 20; index++) context.setConfiguration(quietConfiguration());
                return null;
            });
            var close = executor.submit(() -> { start.await(); capture.close(); return null; });
            start.countDown();
            reconfiguration.get(10, TimeUnit.SECONDS);
            close.get(10, TimeUnit.SECONDS);
            assertDetached(context.getConfiguration());
            context.setConfiguration(quietConfiguration());
            assertDetached(context.getConfiguration());
        }
    }

    @Test
    void boundsProxyOnlySuppressedGraph() {
        LogContextState state = new LogContextState("test", "dev.example", false);
        EventBuffer buffer = new EventBuffer(state.instanceId(), 10, 64 * 1024);
        RuntimeException root = new RuntimeException();
        root.setStackTrace(new StackTraceElement[0]);
        for (int index = 0; index < 200; index++) {
            RuntimeException child = new RuntimeException();
            child.setStackTrace(new StackTraceElement[0]);
            root.addSuppressed(child);
        }
        LogEvent event = mock(LogEvent.class);
        when(event.getLevel()).thenReturn(Level.ERROR);
        when(event.getLoggerName()).thenReturn("dev.example.Service");
        when(event.getThrownProxy()).thenReturn(new ThrowableProxy(root));
        Log4j2Capture capture = new Log4j2Capture(buffer, state);
        capture.start();
        capture.append(event);
        var snapshot = buffer.batch(state.applicationId(), 0, 25, state.instanceId()).events().getFirst();
        assertThat(snapshot.causes().getFirst().suppressed()).hasSizeLessThanOrEqualTo(31);
        assertThat(snapshot.flags()).contains("TRUNCATED");
        capture.close();
    }

    @Test
    void reinstallsAfterReconfigurationWithoutDuplicatesAndDetachesAllConfigurations() {
        try (LoggerContext context = new LoggerContext("reconfiguration-test")) {
            DefaultConfiguration first = quietConfiguration();
            context.start(first);
            LogContextState state = new LogContextState("test", "dev.example", false);
            EventBuffer buffer = new EventBuffer(state.instanceId(), 10, 64 * 1024);
            Log4j2Capture capture = Log4j2Capture.install(context, buffer, state, "WARN");
            assertThat(Log4j2Capture.install(context, buffer, state, "WARN")).isSameAs(capture);
            context.getLogger("dev.example.normal").error("first-root");
            context.getLogger("dev.example.private.child").error("first-private");
            DefaultConfiguration second = quietConfiguration();
            Appender applicationAppender = mock(Appender.class);
            when(applicationAppender.getName()).thenReturn("application-existing");
            second.addAppender(applicationAppender);
            second.getRootLogger().addAppender(applicationAppender, Level.FATAL, null);
            context.setConfiguration(second);
            context.getLogger("dev.example.normal").error("second-root");
            context.getLogger("dev.example.private.child").error("second-private");
            assertThat(buffer.batch(state.applicationId(), 0, 25, state.instanceId()).events())
                    .extracting(item -> item.message())
                    .containsExactly("first-root", "first-private", "second-root", "second-private");
            assertDetached(first);
            assertThat(second.getRootLogger().getLevel()).isEqualTo(Level.ERROR);
            assertThat(second.getRootLogger().getAppenders()).containsEntry("application-existing", applicationAppender);
            assertThat(second.getLoggers().get("dev.example.private").isAdditive()).isFalse();
            capture.close();
            capture.close();
            assertDetached(second);
            assertThat(second.getRootLogger().getAppenders()).containsEntry("application-existing", applicationAppender);
            DefaultConfiguration third = quietConfiguration();
            context.setConfiguration(third);
            assertDetached(third);
        }
    }

    static DefaultConfiguration quietConfiguration() {
        DefaultConfiguration configuration = new DefaultConfiguration();
        for (String name : configuration.getRootLogger().getAppenders().keySet()) {
            configuration.getRootLogger().removeAppender(name);
        }
        configuration.addLogger("dev.example.private", new LoggerConfig("dev.example.private", Level.ERROR, false));
        configuration.addLogger("dev.example.private.child", new LoggerConfig("dev.example.private.child", Level.ERROR, true));
        return configuration;
    }

    private static void assertDetached(Configuration configuration) {
        assertThat((Appender) configuration.getAppender("logcontext-capture")).isNull();
        assertThat(configuration.getRootLogger().getAppenders()).doesNotContainKey("logcontext-capture");
        for (LoggerConfig logger : configuration.getLoggers().values()) {
            assertThat(logger.getAppenders()).doesNotContainKey("logcontext-capture");
        }
    }

    @Test
    void doesNotConstructProxyForActualThrowableAndFailsClosedOnBrokenMessage() {
        LogContextState state = new LogContextState("test", "dev.example", false);
        EventBuffer buffer = new EventBuffer(state.instanceId(), 10, 64 * 1024);
        Log4j2Capture capture = new Log4j2Capture(buffer, state);
        capture.start();
        LogEvent event = mock(LogEvent.class);
        when(event.getLevel()).thenReturn(Level.ERROR);
        when(event.getLoggerName()).thenReturn("dev.example.Service");
        when(event.getThrown()).thenReturn(new RuntimeException());
        when(event.getThrownProxy()).thenThrow(new AssertionError("proxy must not be requested"));
        capture.append(event);
        verify(event, never()).getThrownProxy();
        SimpleMessage message = new SimpleMessage("unused") {
            @Override public String getFormattedMessage() { throw new IllegalStateException("synthetic-private"); }
        };
        capture.append(Log4jLogEvent.newBuilder().setLoggerName("dev.example.Service").setLevel(Level.ERROR)
                .setMessage(message).build());
        assertThat(state.failureCount()).isEqualTo(1);
        assertThat(buffer.batch(state.applicationId(), 0, 25, state.instanceId()).events()).hasSize(2);
        capture.getHandler().error("synthetic-private", event, new RuntimeException("synthetic-private"));
        assertThat(state.failureCount()).isEqualTo(2);
        capture.close();
    }

    @Test
    void capturesSyntheticLog4j2EventAndSanitizesBeforeBuffering() {
        LogContextState state = new LogContextState("test", "dev.example", false);
        EventBuffer buffer = new EventBuffer(state.instanceId(), 10, 64 * 1024);
        Log4j2Capture capture = new Log4j2Capture(buffer, state);
        capture.start();
        capture.append(event(Level.ERROR, "dev.example.Service",
                "Authorization: Bearer syntheticSecretValue123 password=synthetic-password user@example.test 12345678900", null));

        var snapshot = buffer.batch(state.applicationId(), 0, 25, state.instanceId()).events().getFirst();
        String json = new String(ProtocolJson.bytes(snapshot), StandardCharsets.UTF_8);
        assertThat(snapshot.severity()).isEqualTo(Severity.ERROR);
        assertThat(json).doesNotContain("syntheticSecretValue123", "synthetic-password", "user@example.test", "12345678900")
                .contains("[REDACTED:TOKEN]");
        capture.stop();
    }

    @Test
    void mapsSeverityAndUsesWarnAsDefaultMinimum() {
        LogContextState state = new LogContextState("test", "dev.example", false);
        EventBuffer buffer = new EventBuffer(state.instanceId(), 10, 64 * 1024);
        Log4j2Capture capture = new Log4j2Capture(buffer, state);
        capture.start();
        capture.append(event(Level.INFO, "dev.example.Service", "synthetic-info", null));
        capture.append(event(Level.WARN, "dev.example.Service", "synthetic-warning", null));
        capture.append(event(Level.ERROR, "dev.example.Service", "synthetic-error", null));

        var events = buffer.batch(state.applicationId(), 0, 25, state.instanceId()).events();
        assertThat(events).extracting(item -> item.severity()).containsExactly(Severity.WARN, Severity.ERROR);
        capture.stop();

        LogContextState traceState = new LogContextState("trace-test", "dev.example", false);
        EventBuffer traceBuffer = new EventBuffer(traceState.instanceId(), 10, 64 * 1024);
        Log4j2Capture traceCapture = new Log4j2Capture(traceBuffer, traceState, "TRACE");
        traceCapture.start();
        traceCapture.append(event(Level.TRACE, "dev.example.Service", "synthetic-trace", null));
        traceCapture.append(event(Level.DEBUG, "dev.example.Service", "synthetic-debug", null));
        traceCapture.append(event(Level.INFO, "dev.example.Service", "synthetic-info", null));
        traceCapture.append(event(Level.WARN, "dev.example.Service", "synthetic-warning", null));
        traceCapture.append(event(Level.ERROR, "dev.example.Service", "synthetic-error", null));
        traceCapture.append(event(Level.FATAL, "dev.example.Service", "synthetic-fatal", null));
        assertThat(traceBuffer.batch(traceState.applicationId(), 0, 25, traceState.instanceId()).events())
                .extracting(item -> item.severity())
                .containsExactly(Severity.TRACE, Severity.DEBUG, Severity.INFO, Severity.WARN,
                        Severity.ERROR, Severity.ERROR);
        traceCapture.stop();
    }

    @Test
    void capturesMainCauseAndSuppressedStructurallyWithoutStackTextOrLocation() {
        LogContextState state = new LogContextState("test", "dev.example", false);
        EventBuffer buffer = new EventBuffer(state.instanceId(), 10, 64 * 1024);
        Log4j2Capture capture = new Log4j2Capture(buffer, state);
        capture.start();
        IllegalArgumentException root = new IllegalArgumentException("jdbc:synthetic-private");
        root.setStackTrace(new StackTraceElement[]{
                new StackTraceElement("dev.example.Repository", "load", "Private.java", 42)});
        RuntimeException wrapper = new RuntimeException("secret-test", root);
        wrapper.setStackTrace(new StackTraceElement[]{
                new StackTraceElement("dev.example.Service", "run", "Private.java", 7)});
        IllegalStateException suppressed = new IllegalStateException("email@example.test");
        suppressed.setStackTrace(new StackTraceElement[]{
                new StackTraceElement("dev.example.Resource", "close", "Private.java", 3)});
        UnsupportedOperationException nested = new UnsupportedOperationException("synthetic-token");
        nested.setStackTrace(new StackTraceElement[0]);
        suppressed.addSuppressed(nested);
        wrapper.addSuppressed(suppressed);
        capture.append(event(Level.ERROR, "dev.example.Service", "failure", wrapper));

        var snapshot = buffer.batch(state.applicationId(), 0, 25, state.instanceId()).events().getFirst();
        assertThat(snapshot.causes()).extracting(CauseSnapshot::exceptionClass)
                .containsExactly("java.lang.RuntimeException", "java.lang.IllegalArgumentException");
        assertThat(snapshot.causes().getFirst().frames()).containsExactly(
                new FrameSnapshot("dev.example.Service", "run"));
        CauseSnapshot capturedSuppressed = snapshot.causes().getFirst().suppressed().getFirst();
        assertThat(capturedSuppressed.exceptionClass()).isEqualTo("java.lang.IllegalStateException");
        assertThat(capturedSuppressed.frames()).containsExactly(new FrameSnapshot("dev.example.Resource", "close"));
        assertThat(capturedSuppressed.suppressed()).extracting(CauseSnapshot::exceptionClass)
                .containsExactly("java.lang.UnsupportedOperationException");
        assertThat(new String(ProtocolJson.bytes(snapshot), StandardCharsets.UTF_8))
                .doesNotContain("jdbc:", "secret-test", "email@example.test", "synthetic-token", "Private.java");
        capture.stop();
    }

    @Test
    void boundsCausesAndFramesAndMarksTruncation() {
        LogContextState state = new LogContextState("test", "dev.example", false);
        EventBuffer buffer = new EventBuffer(state.instanceId(), 10, 64 * 1024);
        Log4j2Capture capture = new Log4j2Capture(buffer, state, "TRACE");
        capture.start();
        StackTraceElement[] frames = new StackTraceElement[400];
        for (int index = 0; index < frames.length; index++) {
            frames[index] = new StackTraceElement("dev.example.Service", "run", "Private.java", index);
        }
        RuntimeException root = new RuntimeException("synthetic-secret");
        root.setStackTrace(frames);
        for (int index = 0; index < 40; index++) {
            root.addSuppressed(new IllegalStateException("synthetic-secret"));
        }
        capture.append(event(Level.TRACE, "dev.example.Service", "trace", root));

        var snapshot = buffer.batch(state.applicationId(), 0, 25, state.instanceId()).events().getFirst();
        ArrayDeque<CauseSnapshot> pending = new ArrayDeque<>(snapshot.causes());
        int causeCount = 0;
        while (!pending.isEmpty()) {
            CauseSnapshot cause = pending.removeFirst();
            causeCount++;
            assertThat(cause.frames()).hasSizeLessThanOrEqualTo(256);
            pending.addAll(cause.suppressed());
        }
        assertThat(causeCount).isLessThanOrEqualTo(32);
        assertThat(snapshot.causes().getFirst().frames()).hasSizeLessThan(256);
        assertThat(snapshot.flags()).contains("TRUNCATED");
        assertThat(ProtocolJson.bytes(snapshot).length).isLessThanOrEqualTo(32 * 1024);
        capture.stop();
    }

    @Test
    void rejectsInvalidThresholdAndExcludesOwnLoggers() {
        LogContextState state = new LogContextState("test", "dev.example", false);
        EventBuffer buffer = new EventBuffer(state.instanceId(), 10, 64 * 1024);
        assertThatThrownBy(() -> new Log4j2Capture(buffer, state, "FATAL"))
                .isInstanceOf(IllegalArgumentException.class);
        Log4j2Capture capture = new Log4j2Capture(buffer, state);
        capture.start();
        capture.append(event(Level.ERROR, "dev.logcontext.starter.Internal", "synthetic-private", null));
        assertThat(buffer.batch(state.applicationId(), 0, 25, state.instanceId()).events()).isEmpty();
        capture.stop();
    }

    @Test
    void installsOnAnIsolatedLog4j2ContextAndUninstalls() {
        LoggerContext context = new LoggerContext("synthetic-log4j2-context");
        context.start();
        Configuration configuration = context.getConfiguration();
        for (String name : configuration.getRootLogger().getAppenders().keySet()) {
            configuration.getRootLogger().removeAppender(name);
        }
        context.updateLoggers();
        LogContextState state = new LogContextState("test", "dev.example", false);
        EventBuffer buffer = new EventBuffer(state.instanceId(), 10, 64 * 1024);
        Log4j2Capture capture = Log4j2Capture.install(context, buffer, state, "WARN");

        context.getLogger("dev.example.Service").error("synthetic-error");
        assertThat(buffer.batch(state.applicationId(), 0, 25, state.instanceId()).events())
                .extracting(item -> item.message()).containsExactly("synthetic-error");

        capture.uninstall();
        context.getLogger("dev.example.Service").error("synthetic-after-uninstall");
        assertThat(buffer.batch(state.applicationId(), 0, 25, state.instanceId()).events()).hasSize(1);
        context.stop();
    }

    private static LogEvent event(Level level, String logger, String text, Throwable thrown) {
        return Log4jLogEvent.newBuilder()
                .setLoggerName(logger)
                .setLevel(level)
                .setMessage(new SimpleMessage(text))
                .setTimeMillis(1L)
                .setThrown(thrown)
                .build();
    }
}
