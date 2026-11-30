package dev.logcontext.starter;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.LoggingEvent;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxy;
import ch.qos.logback.classic.spi.IThrowableProxy;
import dev.logcontext.protocol.CauseSnapshot;
import dev.logcontext.protocol.FrameSnapshot;
import ch.qos.logback.core.read.ListAppender;
import dev.logcontext.protocol.Severity;
import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.assertj.core.api.Assertions.assertThat;

class LogContextAppenderTest {
    @Test
    void retainsExistingAppenderAndStoresDetailedSanitizedText() {
        LoggerContext context = new LoggerContext();
        Logger root = context.getLogger("ROOT");
        ListAppender<ILoggingEvent> existing = new ListAppender<>();
        existing.setContext(context);
        existing.start();
        root.addAppender(existing);
        LogContextState state = new LogContextState("test-app", "dev.example", false);
        EventBuffer buffer = new EventBuffer(state.instanceId(), 4, 8192);
        LogContextAppender capture = new LogContextAppender(buffer, state);
        capture.setContext(context);
        capture.start();
        root.addAppender(capture);

        LoggingEvent event = new LoggingEvent();
        event.setLoggerName("dev.example.Service");
        event.setLevel(Level.WARN);
        event.setMessage("private-data");
        event.setTimeStamp(1L);
        root.callAppenders(event);

        var batch = buffer.batch(state.applicationId(), 0, 25, state.instanceId());
        assertThat(existing.list).hasSize(1);
        assertThat(batch.events()).hasSize(1);
        assertThat(batch.events().getFirst().message()).isEqualTo("private-data");
        assertThat(batch.events().getFirst().logger()).isEqualTo("dev.example.Service");
        assertThat(batch.events().getFirst().policyVersion()).isEqualTo("detailed-v1");
        assertThat(batch.events().getFirst().severity()).isEqualTo(Severity.WARN);

        root.detachAppender(capture);
        capture.stop();
        root.detachAppender(existing);
        context.stop();
    }

    @Test
    void appenderRedactsSyntheticCredentialsBeforeBufferAndWireSerialization() {
        LogContextState state = new LogContextState("test-app", "dev.example", false);
        EventBuffer buffer = new EventBuffer(state.instanceId(), 4, 8192);
        LogContextAppender capture = new LogContextAppender(buffer, state);
        capture.start();
        LoggingEvent event = new LoggingEvent();
        event.setLoggerName("dev.example.Service");
        event.setLevel(Level.ERROR);
        event.setMessage("Authorization: Bearer syntheticSecretValue123 password=synthetic-password user@example.test 12345678900");
        event.setTimeStamp(1L);
        capture.doAppend(event);
        var snapshot = buffer.batch(state.applicationId(), 0, 25, state.instanceId()).events().getFirst();
        String json = new String(ProtocolJson.bytes(snapshot), StandardCharsets.UTF_8);
        assertThat(json).doesNotContain("syntheticSecretValue123", "synthetic-password", "user@example.test", "12345678900")
                .contains("[REDACTED:TOKEN]");
    }

    @Test
    void attachesOnceRestoresAfterResetAndDetachesAtShutdown() {
        LoggerContext context = new LoggerContext();
        LogContextState state = new LogContextState("test", "dev.example", false);
        EventBuffer buffer = new EventBuffer(state.instanceId(), 4, 8192);
        LogContextAppender first = LogContextAppender.install(context, buffer, state, "WARN");
        assertThat(LogContextAppender.install(context, buffer, state, "WARN")).isSameAs(first);
        context.reset();
        assertThat(context.getLogger("ROOT").getAppender("logcontext-capture")).isSameAs(first);
        assertThat(first.isStarted()).isTrue();
        first.uninstall();
        context.reset();
        assertThat(context.getLogger("ROOT").getAppender("logcontext-capture")).isNull();
        context.stop();
    }

    @Test
    void excludesAllIntegrationLoggersAndDoesNotReadFreeFormFields() {
        LogContextState state = new LogContextState("test", "dev.example", false);
        EventBuffer buffer = new EventBuffer(state.instanceId(), 10, 8192);
        LogContextAppender capture = new LogContextAppender(buffer, state);
        capture.start();
        ILoggingEvent event = mock(ILoggingEvent.class);
        when(event.getLevel()).thenReturn(Level.ERROR);
        when(event.getLoggerName()).thenReturn("dev.logcontext.protocol.Test");
        capture.doAppend(event);
        assertThat(buffer.batch(state.applicationId(), 0, 25, state.instanceId()).events()).isEmpty();
        when(event.getLoggerName()).thenReturn("dev.example.Service");
        when(event.getFormattedMessage()).thenReturn(null);
        capture.doAppend(event);
        verify(event).getFormattedMessage();
        verify(event, never()).getArgumentArray();
        verify(event, never()).getMDCPropertyMap();
        verify(event, never()).getThreadName();
        assertThat(buffer.batch(state.applicationId(), 0, 25, state.instanceId()).events()).hasSize(1);
    }

    @Test
    void preservesMainRootAndNestedSuppressedWithoutFlatteningAndSerializesChildren() {
        LogContextState state = new LogContextState("test", "dev.example", false);
        EventBuffer buffer = new EventBuffer(state.instanceId(), 10, 8192);
        LogContextAppender capture = new LogContextAppender(buffer, state);
        capture.start();
        IllegalArgumentException root = new IllegalArgumentException("jdbc:synthetic-private");
        root.setStackTrace(new StackTraceElement[]{new StackTraceElement("dev.example.Service", "run", "Private.java", 42)});
        RuntimeException wrapper = new RuntimeException("secret-test", root);
        wrapper.setStackTrace(new StackTraceElement[]{new StackTraceElement("dev.example.Handler", "handle", "Private.java", 7)});
        IllegalStateException suppressed = new IllegalStateException("email@example.test");
        suppressed.setStackTrace(new StackTraceElement[]{new StackTraceElement("dev.example.Resource", "close", "Private.java", 3)});
        UnsupportedOperationException nested = new UnsupportedOperationException("synthetic-token");
        nested.setStackTrace(new StackTraceElement[0]);
        suppressed.addSuppressed(nested);
        wrapper.addSuppressed(suppressed);
        LoggingEvent event = new LoggingEvent();
        event.setLoggerName("dev.example.Service");
        event.setLevel(Level.ERROR);
        event.setThrowableProxy(new ThrowableProxy(wrapper));
        capture.doAppend(event);
        var snapshot = buffer.batch(state.applicationId(), 0, 25, state.instanceId()).events().getFirst();
        assertThat(snapshot.causes()).extracting(cause -> cause.exceptionClass())
                .containsExactly("java.lang.RuntimeException", "java.lang.IllegalArgumentException");
        assertThat(snapshot.flags()).doesNotContain("SUPPRESSED_OMITTED", "SANITIZATION_FAILED", "TRUNCATED");
        assertThat(snapshot.causes().getLast().exceptionClass()).isEqualTo("java.lang.IllegalArgumentException");
        assertThat(snapshot.causes().getFirst().suppressed()).hasSize(1);
        CauseSnapshot capturedSuppressed = snapshot.causes().getFirst().suppressed().getFirst();
        assertThat(capturedSuppressed.exceptionClass()).isEqualTo("java.lang.IllegalStateException");
        assertThat(capturedSuppressed.frames()).containsExactly(new FrameSnapshot("dev.example.Resource", "close"));
        assertThat(capturedSuppressed.suppressed()).extracting(CauseSnapshot::exceptionClass)
                .containsExactly("java.lang.UnsupportedOperationException");
        assertThat(new String(ProtocolJson.bytes(snapshot), StandardCharsets.UTF_8))
                .contains("\"suppressed\":[{", "java.lang.UnsupportedOperationException")
                .doesNotContain("jdbc:", "secret-test", "email@example.test", "synthetic-token", "Private.java");
    }

    @Test
    void sharesTotalCauseBudgetAcrossMainNestedAndSuppressedSiblings() {
        LogContextState state = new LogContextState("test", "dev.example", false);
        EventBuffer buffer = new EventBuffer(state.instanceId(), 10, 64 * 1024);
        LogContextAppender capture = new LogContextAppender(buffer, state);
        capture.start();
        RuntimeException root = new RuntimeException("secret");
        root.setStackTrace(new StackTraceElement[0]);
        RuntimeException wrapper = new RuntimeException("secret", root);
        wrapper.setStackTrace(new StackTraceElement[0]);
        RuntimeException parent = wrapper;
        for (int index = 0; index < 40; index++) {
            RuntimeException child = new RuntimeException("secret");
            child.setStackTrace(new StackTraceElement[0]);
            parent.addSuppressed(child);
            parent = child;
        }
        RuntimeException sibling = new RuntimeException("secret");
        sibling.setStackTrace(new StackTraceElement[0]);
        wrapper.addSuppressed(sibling);
        LoggingEvent event = new LoggingEvent();
        event.setLoggerName("dev.example.Service");
        event.setLevel(Level.ERROR);
        event.setThrowableProxy(new ThrowableProxy(wrapper));
        capture.doAppend(event);
        var snapshot = buffer.batch(state.applicationId(), 0, 25, state.instanceId()).events().getFirst();
        assertThat(snapshot.causes()).hasSize(2);
        ArrayDeque<CauseSnapshot> pending = new ArrayDeque<>(snapshot.causes());
        int causes = 0;
        while (!pending.isEmpty()) {
            CauseSnapshot cause = pending.removeFirst();
            causes++;
            assertThat(cause.frames()).hasSizeLessThanOrEqualTo(256);
            pending.addAll(cause.suppressed());
        }
        assertThat(causes).isEqualTo(32);
        assertThat(snapshot.flags()).contains("TRUNCATED").doesNotContain("SANITIZATION_FAILED");
        assertThat(ProtocolJson.bytes(snapshot).length).isLessThanOrEqualTo(32 * 1024);
    }

    @Test
    void failingSuppressedProjectionClosesBoundaryWithoutRetainingPartialStructure() {
        LogContextState state = new LogContextState("test", "dev.example", false);
        EventBuffer buffer = new EventBuffer(state.instanceId(), 10, 8192);
        LogContextAppender capture = new LogContextAppender(buffer, state);
        capture.start();
        IThrowableProxy throwable = mock(IThrowableProxy.class);
        when(throwable.getClassName()).thenReturn("java.lang.RuntimeException");
        when(throwable.getSuppressed()).thenThrow(new IllegalStateException("synthetic-credential"));
        ILoggingEvent event = mock(ILoggingEvent.class);
        when(event.getLevel()).thenReturn(Level.ERROR);
        when(event.getLoggerName()).thenReturn("dev.example.Service");
        when(event.getFormattedMessage()).thenReturn(null);
        when(event.getThrowableProxy()).thenReturn(throwable);
        capture.doAppend(event);
        var snapshot = buffer.batch(state.applicationId(), 0, 25, state.instanceId()).events().getFirst();
        assertThat(snapshot.causes()).isEmpty();
        assertThat(snapshot.flags()).contains("CAPTURE_FAILED");
        assertThat(state.failureCount()).isEqualTo(1);
        assertThat(new String(ProtocolJson.bytes(snapshot), StandardCharsets.UTF_8))
                .doesNotContain("synthetic-credential");
    }

    @Test
    void suppressedFramesShareByteBudgetWithMainAndOmittedSuppressedCauseIsExplicit() {
        LogContextState state = new LogContextState("test", "dev.example", false);
        EventBuffer buffer = new EventBuffer(state.instanceId(), 10, 64 * 1024);
        LogContextAppender capture = new LogContextAppender(buffer, state);
        capture.start();
        RuntimeException wrapper = new RuntimeException("secret");
        wrapper.setStackTrace(new StackTraceElement[0]);
        IllegalStateException child = new IllegalStateException("secret", new IllegalArgumentException("secret"));
        StackTraceElement[] frames = new StackTraceElement[256];
        for (int index = 0; index < frames.length; index++) {
            frames[index] = new StackTraceElement("dev.example.Resource", "close", "Private.java", index);
        }
        child.setStackTrace(frames);
        wrapper.addSuppressed(child);
        LoggingEvent event = new LoggingEvent();
        event.setLoggerName("dev.example.Service");
        event.setLevel(Level.ERROR);
        event.setThrowableProxy(new ThrowableProxy(wrapper));
        capture.doAppend(event);
        var snapshot = buffer.batch(state.applicationId(), 0, 25, state.instanceId()).events().getFirst();
        assertThat(snapshot.causes()).hasSize(1);
        assertThat(snapshot.causes().getFirst().exceptionClass()).isEqualTo("java.lang.RuntimeException");
        assertThat(snapshot.causes().getFirst().suppressed()).hasSize(1);
        assertThat(snapshot.causes().getFirst().suppressed().getFirst().frames()).isNotEmpty().hasSizeLessThan(256);
        assertThat(snapshot.flags()).contains("TRUNCATED", "SUPPRESSED_CAUSE_OMITTED")
                .doesNotContain("SANITIZATION_FAILED");
        assertThat(ProtocolJson.bytes(snapshot).length).isLessThanOrEqualTo(32 * 1024);
    }

    @Test
    void longStackIsTruncatedBeforeProtocolBudgetWithoutSanitizationFallback() {
        LogContextState state = new LogContextState("test", "dev.example", false);
        EventBuffer buffer = new EventBuffer(state.instanceId(), 10, 64 * 1024);
        LogContextAppender capture = new LogContextAppender(buffer, state);
        capture.start();
        StackTraceElement[] frames = new StackTraceElement[256];
        for (int index = 0; index < frames.length; index++) {
            frames[index] = new StackTraceElement("dev.example.Service", "<init>", "Private.java", index);
        }
        RuntimeException failure = new RuntimeException("synthetic-secret");
        failure.setStackTrace(frames);
        LoggingEvent event = new LoggingEvent();
        event.setLoggerName("dev.example.Service");
        event.setLevel(Level.ERROR);
        event.setThrowableProxy(new ThrowableProxy(failure));
        capture.doAppend(event);
        var snapshot = buffer.batch(state.applicationId(), 0, 25, state.instanceId()).events().getFirst();
        assertThat(snapshot.flags()).contains("TRUNCATED").doesNotContain("SANITIZATION_FAILED", "CAPTURE_FAILED");
        assertThat(snapshot.causes()).hasSize(1);
        assertThat(snapshot.causes().getFirst().frames()).isNotEmpty().hasSizeLessThan(256);
        assertThat(snapshot.causes().getFirst().frames().getFirst().methodName()).isEqualTo("<init>");
        assertThat(ProtocolJson.bytes(snapshot).length).isLessThanOrEqualTo(32 * 1024);
    }
}
