package dev.logcontext.starter;

import org.slf4j.ILoggerFactory;
import org.slf4j.LoggerFactory;

/** Selects only a backend that is already the application's active SLF4J provider. */
final class LogContextCaptureInstaller {
    private static final String LOGBACK_FACTORY = "ch.qos.logback.classic.LoggerContext";
    private static final String LOG4J2_FACTORY = "org.apache.logging.slf4j.Log4jLoggerFactory";
    private static final String LOGBACK_ADAPTER = "dev.logcontext.starter.LogbackCaptureInstaller";
    private static final String LOG4J2_ADAPTER = "dev.logcontext.starter.Log4j2Capture";

    private LogContextCaptureInstaller() { }

    static LogContextCapture install(EventBuffer buffer, LogContextState state, String minimumLevel) {
        return install(buffer, state, minimumLevel, Thread.currentThread().getContextClassLoader());
    }

    static LogContextCapture install(EventBuffer buffer, LogContextState state, String minimumLevel,
                                     ClassLoader applicationClassLoader) {
        return install(LoggerFactory.getILoggerFactory(), buffer, state, minimumLevel, applicationClassLoader);
    }

    static LogContextCapture install(ILoggerFactory factory, EventBuffer buffer, LogContextState state,
                                    String minimumLevel) {
        return install(factory, buffer, state, minimumLevel, Thread.currentThread().getContextClassLoader());
    }

    static LogContextCapture install(ILoggerFactory factory, EventBuffer buffer, LogContextState state,
                                    String minimumLevel, ClassLoader applicationClassLoader) {
        Backend backend = backendFor(factory.getClass());
        if (backend == Backend.LOGBACK) {
            return installAdapter(LOGBACK_ADAPTER, buffer, state, minimumLevel, applicationClassLoader);
        }
        if (backend == Backend.LOG4J2) {
            return installAdapter(LOG4J2_ADAPTER, buffer, state, minimumLevel, applicationClassLoader);
        }
        throw new IllegalStateException("No supported logging backend is active");
    }

    static Backend backendFor(Class<?> factoryClass) {
        return backendForName(factoryClass.getName(), isInstanceOf(factoryClass, LOGBACK_FACTORY));
    }

    static Backend backendForName(String className) {
        return backendForName(className, false);
    }

    static Backend backendForName(String className, boolean logbackFactory) {
        if (LOG4J2_FACTORY.equals(className)) return Backend.LOG4J2;
        return logbackFactory ? Backend.LOGBACK : Backend.UNSUPPORTED;
    }

    enum Backend { LOGBACK, LOG4J2, UNSUPPORTED }

    private static boolean isInstanceOf(Class<?> candidate, String typeName) {
        for (Class<?> type = candidate; type != null; type = type.getSuperclass()) {
            if (typeName.equals(type.getName())) return true;
        }
        return false;
    }

    private static LogContextCapture installAdapter(String adapterName, EventBuffer buffer, LogContextState state,
                                                    String minimumLevel, ClassLoader applicationClassLoader) {
        try {
            Class<?> adapter = Class.forName(adapterName, true, LogContextCaptureInstaller.class.getClassLoader());
            return (LogContextCapture) adapter.getMethod("install", EventBuffer.class, LogContextState.class,
                            String.class, ClassLoader.class)
                    .invoke(null, buffer, state, minimumLevel, applicationClassLoader);
        } catch (ReflectiveOperationException | LinkageError failure) {
            // Reflection failures may wrap backend exceptions containing target data.
            throw new IllegalStateException("Logging backend capture adapter is unavailable");
        }
    }
}
