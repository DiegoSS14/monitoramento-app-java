package dev.logcontext.starter;

/** Isolates optional Logback linkage from the backend-neutral starter lifecycle. */
final class LogbackCaptureInstaller {
    private LogbackCaptureInstaller() { }

    public static LogContextCapture install(EventBuffer buffer, LogContextState state, String minimumLevel) {
        return LogContextAppender.install(buffer, state, minimumLevel);
    }

    public static LogContextCapture install(EventBuffer buffer, LogContextState state, String minimumLevel,
                                             ClassLoader applicationClassLoader) {
        return install(buffer, state, minimumLevel);
    }
}
