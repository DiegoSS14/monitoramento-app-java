package dev.logcontext.starter;

import dev.logcontext.protocol.CauseSnapshot;
import dev.logcontext.protocol.ConservativeEventSanitizer;
import dev.logcontext.protocol.EventSnapshot;
import dev.logcontext.protocol.FrameSnapshot;
import dev.logcontext.protocol.ProtocolV1;
import dev.logcontext.protocol.Severity;
import java.beans.PropertyChangeListener;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Appender;
import org.apache.logging.log4j.core.ErrorHandler;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.apache.logging.log4j.core.config.Property;
import org.apache.logging.log4j.core.impl.ThrowableProxy;
import org.apache.logging.log4j.core.impl.ExtendedStackTraceElement;

/** Optional Log4j2 adapter; only sanitized, bounded snapshots are retained. */
public final class Log4j2Capture extends AbstractAppender implements LogContextCapture {
    private static final String APPENDER_NAME = "logcontext-capture";
    private static final String OWN_PREFIX = "dev.logcontext";
    private final EventBuffer buffer;
    private final LogContextState state;
    private final ConservativeEventSanitizer sanitizer = new ConservativeEventSanitizer();
    private final Severity minimumSeverity;
    private volatile LoggerContext installedContext;
    // Guarded by installedContext's monitor; no independent lock/lock ordering.
    private Configuration attachedConfiguration;
    private final PropertyChangeListener configurationListener = event -> {
        if (LoggerContext.PROPERTY_CONFIG.equals(event.getPropertyName())) reattach();
    };

    Log4j2Capture(EventBuffer buffer, LogContextState state) {
        this(buffer, state, "WARN");
    }

    Log4j2Capture(EventBuffer buffer, LogContextState state, String minimumLevel) {
        super(APPENDER_NAME, null, null, true, Property.EMPTY_ARRAY);
        this.buffer = buffer;
        this.state = state;
        this.minimumSeverity = parseMinimum(minimumLevel);
        setHandler(new ErrorHandler() {
            @Override public void error(String message) { state.captureFailure(); }
            @Override public void error(String message, Throwable failure) { state.captureFailure(); }
            @Override public void error(String message, LogEvent event, Throwable failure) { state.captureFailure(); }
        });
    }

    public static Log4j2Capture install(EventBuffer buffer, LogContextState state) {
        return install(buffer, state, "WARN");
    }

    public static Log4j2Capture install(EventBuffer buffer, LogContextState state, String minimumLevel) {
        return install(buffer, state, minimumLevel, Thread.currentThread().getContextClassLoader());
    }

    public static Log4j2Capture install(EventBuffer buffer, LogContextState state, String minimumLevel,
                                       ClassLoader applicationClassLoader) {
        if (!(LogManager.getContext(applicationClassLoader, false) instanceof LoggerContext context)) {
            throw new IllegalStateException("No supported Log4j2 context is active");
        }
        return install(context, buffer, state, minimumLevel);
    }

    static Log4j2Capture install(LoggerContext context, EventBuffer buffer, LogContextState state,
                                 String minimumLevel) {
        synchronized (context) {
            Configuration configuration = context.getConfiguration();
            Appender existing = configuration.getAppender(APPENDER_NAME);
            if (existing instanceof Log4j2Capture capture) {
                if (capture.buffer == buffer) return capture;
                capture.uninstall();
            } else if (existing != null) {
                throw new IllegalStateException("Capture appender name already in use");
            }
            Log4j2Capture capture = new Log4j2Capture(buffer, state, minimumLevel);
            capture.installedContext = context;
            capture.attach(configuration);
            context.addPropertyChangeListener(capture.configurationListener);
            context.updateLoggers();
            return capture;
        }
    }

    private void attach(Configuration configuration) {
        Appender existing = configuration.getAppender(APPENDER_NAME);
        if (existing != null && existing != this) {
            state.captureFailure();
            return; // Never replace an application's appender, including after reconfiguration.
        }
        start(); // Log4j stops appenders belonging to the old configuration before publishing the new one.
        configuration.addAppender(this);
        configuration.getRootLogger().addAppender(this, toLog4jLevel(minimumSeverity), null);
        // Each event reaches exactly one terminal LoggerConfig: root or its nearest nonadditive ancestor.
        for (LoggerConfig logger : configuration.getLoggers().values()) {
            if (logger != configuration.getRootLogger() && !logger.isAdditive()) {
                logger.addAppender(this, toLog4jLevel(minimumSeverity), null);
            }
        }
        attachedConfiguration = configuration;
    }

    private void detach() {
        Configuration configuration = attachedConfiguration;
        if (configuration == null) return;
        detach(configuration.getRootLogger());
        for (LoggerConfig logger : configuration.getLoggers().values()) detach(logger);
        configuration.getAppenders().remove(APPENDER_NAME, this);
        attachedConfiguration = null;
    }

    private void detach(LoggerConfig logger) {
        if (logger.getAppenders().get(APPENDER_NAME) == this) logger.removeAppender(APPENDER_NAME);
    }

    private void reattach() {
        LoggerContext context = installedContext;
        if (context == null) return;
        synchronized (context) {
            if (installedContext != context) return;
            // updateLoggers also publishes PROPERTY_CONFIG for the unchanged configuration.
            if (attachedConfiguration == context.getConfiguration()) return;
            try {
                detach();
                attach(context.getConfiguration());
                if (attachedConfiguration != null) context.updateLoggers();
            } catch (RuntimeException | LinkageError ignored) {
                state.captureFailure(); // No backend failure/payload reaches StatusLogger.
            }
        }
    }

    @Override
    public void append(LogEvent event) {
        long sequence = 0;
        Instant occurredAt = Instant.EPOCH;
        CaptureBudget budget = new CaptureBudget();
        Set<String> flags = new HashSet<>();
        try {
            if (event == null || !isStarted()) return;
            Severity severity = severity(event.getLevel());
            if (severity == null || severity.ordinal() < minimumSeverity.ordinal()) return;
            String logger = event.getLoggerName();
            if (logger != null && (logger.equals(OWN_PREFIX) || logger.startsWith(OWN_PREFIX + "."))) return;
            Throwable actual = event.getThrown();
            // Do not ask Log4j to build a recursive proxy graph when the bounded Throwable view suffices.
            ThrowableProxy proxy = actual == null ? event.getThrownProxy() : null;
            if (logger == null && actual == null && proxy == null) return;
            sequence = buffer.nextSequence();
            occurredAt = Instant.ofEpochMilli(event.getTimeMillis());
            List<CauseSnapshot> causes = actual != null ? captureCauses(new ActualThrowable(actual), budget, flags)
                    : proxy == null ? List.of() : captureCauses(new ProxyThrowable(proxy), budget, flags);
            if (budget.truncated) flags.add("TRUNCATED");
            String message = event.getMessage() == null ? null : event.getMessage().getFormattedMessage();
            EventSnapshot snapshot = sanitizer.sanitize(state.applicationId(), buffer.instanceId(), sequence,
                    occurredAt, severity, logger, message, causes, flags, budget.truncated);
            buffer.add(snapshot);
        } catch (RuntimeException | LinkageError | AssertionError ignored) {
            state.captureFailure();
            try {
                if (sequence == 0) sequence = buffer.nextSequence();
                buffer.add(sanitizer.sanitize(state.applicationId(), buffer.instanceId(), sequence,
                        occurredAt, Severity.ERROR, null,
                        "x".repeat(ProtocolV1.MAX_MESSAGE_CHARS + 1), List.of(),
                        Set.of("CAPTURE_FAILED"), false));
            } catch (RuntimeException | LinkageError | AssertionError ignoredAgain) { /* Fail closed. */ }
        }
    }

    private List<CauseSnapshot> captureCauses(ThrowableView root, CaptureBudget budget, Set<String> flags) {
        List<ThrowableView> chain = new ArrayList<>();
        List<CauseSnapshot> snapshots = new ArrayList<>();
        ThrowableView current = root;
        while (current != null && chain.size() < ProtocolV1.MAX_CAUSES) {
            CauseSnapshot snapshot = structuralCause(current, budget);
            if (snapshot == null) break;
            chain.add(current);
            snapshots.add(snapshot);
            current = current.cause();
        }
        if (current != null) budget.truncated = true;
        for (int index = 0; index < chain.size(); index++) {
            CauseSnapshot snapshot = snapshots.get(index);
            List<CauseSnapshot> suppressed = suppressed(chain.get(index), budget, flags, 1);
            snapshots.set(index, new CauseSnapshot(snapshot.exceptionClass(), snapshot.frames(),
                    snapshot.truncated() || budget.truncated, suppressed));
        }
        return List.copyOf(snapshots);
    }

    private CauseSnapshot structuralCause(ThrowableView throwable, CaptureBudget budget) {
        if (budget.causes >= ProtocolV1.MAX_CAUSES) {
            budget.truncated = true;
            return null;
        }
        String className = safeClass(throwable.className());
        if (className == null) {
            className = "dev.logcontext.InvalidThrowable";
        }
        int cost = 128 + 6 * className.length();
        if (cost > budget.bytes) {
            budget.truncated = true;
            return null;
        }
        budget.bytes -= cost;
        budget.causes++;
        StackTraceElement[] stack = throwable.stackTrace();
        int length = stack == null ? 0 : stack.length;
        int count = Math.min(length, ProtocolV1.MAX_FRAMES_PER_CAUSE);
        List<FrameSnapshot> frames = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            StackTraceElement frame = stack[index];
            if (frame == null) continue;
            String declaringClass = safeClass(frame.getClassName());
            String method = safeMethod(frame.getMethodName());
            if (declaringClass == null || method == null) continue;
            int frameCost = 128 + 6 * (declaringClass.length() + method.length());
            if (frameCost > budget.bytes) break;
            frames.add(new FrameSnapshot(declaringClass, method));
            budget.bytes -= frameCost;
        }
        boolean truncated = length > count || frames.size() < count;
        budget.truncated |= truncated;
        return new CauseSnapshot(className, frames, truncated);
    }

    private List<CauseSnapshot> suppressed(ThrowableView parent, CaptureBudget budget,
                                           Set<String> flags, int depth) {
        List<? extends ThrowableView> children = parent.suppressed();
        if (children == null || children.isEmpty()) return List.of();
        List<CauseSnapshot> result = new ArrayList<>();
        for (ThrowableView child : children) {
            if (child == null) {
                budget.truncated = true;
                continue;
            }
            if (depth >= ProtocolV1.MAX_CAUSES || budget.causes >= ProtocolV1.MAX_CAUSES) {
                budget.truncated = true;
                break;
            }
            CauseSnapshot snapshot = structuralCause(child, budget);
            if (snapshot == null) break;
            boolean omittedCause = child.cause() != null;
            if (omittedCause) {
                budget.truncated = true;
                flags.add("SUPPRESSED_CAUSE_OMITTED");
            }
            List<CauseSnapshot> nested = suppressed(child, budget, flags, depth + 1);
            result.add(new CauseSnapshot(snapshot.exceptionClass(), snapshot.frames(),
                    snapshot.truncated() || omittedCause || budget.truncated, nested));
        }
        return List.copyOf(result);
    }

    private static Severity parseMinimum(String value) {
        try {
            Severity severity = Severity.valueOf(value);
            if (severity == Severity.ERROR || severity == Severity.WARN || severity == Severity.INFO
                    || severity == Severity.DEBUG || severity == Severity.TRACE) return severity;
        } catch (RuntimeException ignored) { /* Convert to a safe configuration error below. */ }
        throw new IllegalArgumentException("Invalid capture level");
    }

    private static Level toLog4jLevel(Severity severity) {
        return switch (severity) {
            case TRACE -> Level.TRACE;
            case DEBUG -> Level.DEBUG;
            case INFO -> Level.INFO;
            case WARN -> Level.WARN;
            case ERROR -> Level.ERROR;
        };
    }

    private static Severity severity(Level level) {
        if (level == null) return null;
        if (level == Level.FATAL || level == Level.ERROR) return Severity.ERROR;
        if (level == Level.WARN) return Severity.WARN;
        if (level == Level.INFO) return Severity.INFO;
        if (level == Level.DEBUG) return Severity.DEBUG;
        if (level == Level.TRACE) return Severity.TRACE;
        return null;
    }

    private static String safeClass(String value) {
        if (value == null || value.length() > 512
                || !value.matches("[A-Za-z_$][A-Za-z0-9_$]*(?:\\.[A-Za-z_$][A-Za-z0-9_$]*)+")) return null;
        return value;
    }

    private static String safeMethod(String value) {
        if (value == null || value.length() > 256
                || !value.matches("(?:[A-Za-z_$][A-Za-z0-9_$]*|<init>|<clinit>)")) return null;
        return value;
    }

    @Override
    public void uninstall() {
        LoggerContext context = installedContext;
        if (context != null) {
            synchronized (context) {
                if (installedContext != context) return;
                installedContext = null;
                context.removePropertyChangeListener(configurationListener);
                detach();
                context.updateLoggers();
                stop();
            }
        } else {
            stop();
        }
    }

    private interface ThrowableView {
        String className();
        StackTraceElement[] stackTrace();
        ThrowableView cause();
        List<? extends ThrowableView> suppressed();
    }

    private record ActualThrowable(Throwable throwable) implements ThrowableView {
        @Override public String className() { return throwable.getClass().getName(); }
        @Override public StackTraceElement[] stackTrace() { return throwable.getStackTrace(); }
        @Override public ThrowableView cause() {
            return throwable.getCause() == null ? null : new ActualThrowable(throwable.getCause());
        }
        @Override public List<ActualThrowable> suppressed() {
            Throwable[] items = throwable.getSuppressed();
            int count = Math.min(items.length, ProtocolV1.MAX_CAUSES + 1);
            List<ActualThrowable> result = new ArrayList<>(count);
            for (int index = 0; index < count; index++) result.add(new ActualThrowable(items[index]));
            return result;
        }
    }

    private record ProxyThrowable(ThrowableProxy proxy) implements ThrowableView {
        @Override public String className() { return proxy.getName(); }
        @Override public StackTraceElement[] stackTrace() {
            ExtendedStackTraceElement[] extended = proxy.getExtendedStackTrace();
            if (extended == null) return new StackTraceElement[0];
            int count = Math.min(extended.length, ProtocolV1.MAX_FRAMES_PER_CAUSE + 1);
            StackTraceElement[] result = new StackTraceElement[count];
            for (int index = 0; index < count; index++) {
                result[index] = extended[index] == null ? null : extended[index].getStackTraceElement();
            }
            return result;
        }
        @Override public ThrowableView cause() {
            return proxy.getCauseProxy() == null ? null : new ProxyThrowable(proxy.getCauseProxy());
        }
        @Override public List<ProxyThrowable> suppressed() {
            ThrowableProxy[] items = proxy.getSuppressedProxies();
            if (items == null) return List.of();
            int count = Math.min(items.length, ProtocolV1.MAX_CAUSES + 1);
            List<ProxyThrowable> result = new ArrayList<>(count);
            for (int index = 0; index < count; index++) {
                if (items[index] != null) result.add(new ProxyThrowable(items[index]));
            }
            return result;
        }
    }

    private static final class CaptureBudget {
        private int bytes = ProtocolV1.MAX_EVENT_BYTES - 2048;
        private int causes;
        private boolean truncated;
    }
}
