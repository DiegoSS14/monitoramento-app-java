package dev.logcontext.starter;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.classic.spi.StackTraceElementProxy;
import ch.qos.logback.classic.spi.LoggerContextListener;
import ch.qos.logback.core.Appender;
import ch.qos.logback.core.AppenderBase;
import org.slf4j.LoggerFactory;
import dev.logcontext.protocol.CauseSnapshot;
import dev.logcontext.protocol.ConservativeEventSanitizer;
import dev.logcontext.protocol.EventSnapshot;
import dev.logcontext.protocol.FrameSnapshot;
import dev.logcontext.protocol.ProtocolV1;
import dev.logcontext.protocol.Severity;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Captures a bounded, sanitized structural projection only; never retains a logging event. */
public final class LogContextAppender extends AppenderBase<ILoggingEvent> implements LoggerContextListener, LogContextCapture {
    private static final String OWN_PREFIX = "dev.logcontext";
    private final EventBuffer buffer;
    private final LogContextState state;
    private final ConservativeEventSanitizer sanitizer = new ConservativeEventSanitizer();
    private final Level minimumLevel;
    private volatile boolean removed;

    public LogContextAppender(EventBuffer buffer, LogContextState state) {
        this(buffer, state, "WARN");
    }

    LogContextAppender(EventBuffer buffer, LogContextState state, String level) {
        this.buffer = buffer;
        this.state = state;
        if (!Set.of("TRACE", "DEBUG", "INFO", "WARN", "ERROR").contains(level)) {
            throw new IllegalArgumentException("Invalid capture level");
        }
        this.minimumLevel = Level.toLevel(level);
    }

    @Override
    protected void append(ILoggingEvent event) {
        long sequence = 0;
        Instant now = Instant.EPOCH;
        List<CauseSnapshot> causes = List.of();
        CaptureBudget budget = new CaptureBudget();
        Set<String> flags = new HashSet<>();
        try {
            if (event == null || event.getLevel() == null || event.getLevel().toInt() < minimumLevel.toInt()
                    || event.getLoggerName() != null && (event.getLoggerName().equals(OWN_PREFIX)
                    || event.getLoggerName().startsWith(OWN_PREFIX + "."))) return;
            if (event.getLoggerName() == null && event.getThrowableProxy() == null) return;
            sequence = buffer.nextSequence();
            now = Instant.ofEpochMilli(event.getTimeStamp());
            IThrowableProxy throwable = event.getThrowableProxy();
            if (throwable != null) {
                List<CauseSnapshot> snapshots = new ArrayList<>();
                List<IThrowableProxy> main = new ArrayList<>();
                // Main chain has priority; suppressed never consumes a main-chain slot first.
                while (throwable != null && main.size() < ProtocolV1.MAX_CAUSES) {
                    CauseSnapshot snapshot = structuralCause(throwable, budget, flags);
                    if (snapshot == null) break;
                    main.add(throwable);
                    snapshots.add(snapshot);
                    throwable = throwable.getCause();
                }
                if (throwable != null) budget.truncated = true;
                for (int index = 0; index < main.size(); index++) {
                    CauseSnapshot snapshot = snapshots.get(index);
                    List<CauseSnapshot> children = suppressed(main.get(index), budget, flags, 1);
                    snapshots.set(index, new CauseSnapshot(snapshot.exceptionClass(), snapshot.frames(),
                            snapshot.truncated() || budget.truncated, children));
                }
                causes = List.copyOf(snapshots);
            }
            if (budget.truncated) flags.add("TRUNCATED");
            EventSnapshot snapshot = sanitizer.sanitize(state.applicationId(), buffer.instanceId(), sequence,
                    now, Severity.valueOf(event.getLevel().toString()), safeLoggerName(event),
                    safeFormattedMessage(event), causes, flags, budget.truncated);
            buffer.add(snapshot);
        } catch (RuntimeException ignored) {
            state.captureFailure();
            try {
                if (sequence == 0) sequence = buffer.nextSequence();
                buffer.add(sanitizer.sanitize(state.applicationId(), buffer.instanceId(), sequence,
                        now, Severity.ERROR, null, "x".repeat(ProtocolV1.MAX_MESSAGE_CHARS + 1),
                        List.of(), Set.of("CAPTURE_FAILED"), false));
            } catch (RuntimeException ignoredAgain) { /* Fail closed; metrics remain in memory only. */ }
        }
    }

    private String safeFormattedMessage(ILoggingEvent event) {
        if (event == null) return null;
        try {
            return event.getFormattedMessage();
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private String safeLoggerName(ILoggingEvent event) {
        try { return event == null ? null : event.getLoggerName(); }
        catch (RuntimeException ignored) { return null; }
    }

    private CauseSnapshot structuralCause(IThrowableProxy throwable, CaptureBudget budget, Set<String> flags) {
        if (budget.causes >= ProtocolV1.MAX_CAUSES) { budget.truncated = true; return null; }
        String className = safeClass(throwable.getClassName());
        if (className == null) { className = "dev.logcontext.SuppressedType"; flags.add("INVALID_STRUCTURE"); }
        int causeCost = 128 + 6 * className.length();
        if (causeCost > budget.bytes) { budget.truncated = true; return null; }
        budget.bytes -= causeCost;
        budget.causes++;
        List<FrameSnapshot> frames = new ArrayList<>();
        StackTraceElementProxy[] stack = throwable.getStackTraceElementProxyArray();
        int length = stack == null ? 0 : stack.length;
        int count = Math.min(length, ProtocolV1.MAX_FRAMES_PER_CAUSE);
        for (int index = 0; index < count; index++) {
            StackTraceElementProxy proxy = stack[index];
            if (proxy == null || proxy.getStackTraceElement() == null) continue;
            var frame = proxy.getStackTraceElement();
            String declaring = safeClass(frame.getClassName());
            String method = safeMethod(frame.getMethodName());
            if (declaring == null || method == null) continue;
            int cost = 128 + 6 * (declaring.length() + method.length());
            if (cost > budget.bytes) break;
            frames.add(new FrameSnapshot(declaring, method));
            budget.bytes -= cost;
        }
        boolean truncated = length > count || frames.size() < count;
        budget.truncated |= truncated;
        return new CauseSnapshot(className, frames, truncated);
    }

    private List<CauseSnapshot> suppressed(IThrowableProxy parent, CaptureBudget budget, Set<String> flags, int depth) {
        IThrowableProxy[] children = parent.getSuppressed();
        if (children == null || children.length == 0) return List.of();
        List<CauseSnapshot> result = new ArrayList<>();
        for (IThrowableProxy child : children) {
            if (child == null) { budget.truncated = true; continue; }
            if (depth >= ProtocolV1.MAX_CAUSES || budget.causes >= ProtocolV1.MAX_CAUSES) {
                budget.truncated = true;
                break;
            }
            CauseSnapshot snapshot = structuralCause(child, budget, flags);
            if (snapshot == null) break;
            // The DTO models nested suppressed, but not a cause chain owned by a suppressed exception.
            boolean omittedCause = child.getCause() != null;
            if (omittedCause) { budget.truncated = true; flags.add("SUPPRESSED_CAUSE_OMITTED"); }
            List<CauseSnapshot> nested = suppressed(child, budget, flags, depth + 1);
            result.add(new CauseSnapshot(snapshot.exceptionClass(), snapshot.frames(),
                    snapshot.truncated() || omittedCause || budget.truncated, nested));
        }
        return List.copyOf(result);
    }

    private static final class CaptureBudget {
        private int bytes = ProtocolV1.MAX_EVENT_BYTES - 2048;
        private int causes;
        private boolean truncated;
    }

    private String safeClass(String value) {
        if (value == null || value.length() > 512 || !value.matches("[A-Za-z_$][A-Za-z0-9_$]*(?:\\.[A-Za-z_$][A-Za-z0-9_$]*)+")) return null;
        return value;
    }

    private String safeMethod(String value) {
        if (value == null || value.length() > 256 || !value.matches("(?:[A-Za-z_$][A-Za-z0-9_$]*|<init>|<clinit>)")) return null;
        return value;
    }

    public static LogContextAppender install(EventBuffer buffer, LogContextState state) {
        return install(buffer, state, "WARN");
    }

    static LogContextAppender install(EventBuffer buffer, LogContextState state, String level) {
        LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
        return install(context, buffer, state, level);
    }

    static LogContextAppender install(LoggerContext context, EventBuffer buffer, LogContextState state, String level) {
        synchronized (context) {
            Logger root = context.getLogger("ROOT");
            Appender<ILoggingEvent> previous = root.getAppender("logcontext-capture");
            if (previous instanceof LogContextAppender capture) {
                if (capture.buffer == buffer) return capture;
                capture.uninstall();
            }
            LogContextAppender appender = new LogContextAppender(buffer, state, level);
            appender.setContext(context);
            appender.setName("logcontext-capture");
            appender.start();
            root.addAppender(appender);
            context.addListener(appender);
            return appender;
        }
    }

    public void uninstall() {
        removed = true;
        if (getContext() instanceof LoggerContext context) {
            context.getLogger("ROOT").detachAppender(this);
            context.removeListener(this);
        }
        stop();
    }

    @Override public boolean isResetResistant() { return true; }
    @Override public void onStart(LoggerContext context) { }
    @Override public void onReset(LoggerContext context) {
        if (!removed) {
            start();
            context.getLogger("ROOT").addAppender(this);
        }
    }
    @Override public void onStop(LoggerContext context) { stop(); }
    @Override public void onLevelChange(Logger logger, Level level) { }
}
