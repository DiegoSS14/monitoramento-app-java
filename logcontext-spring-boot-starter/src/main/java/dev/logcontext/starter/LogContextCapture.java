package dev.logcontext.starter;

/** Lifecycle handle for an optional logging-backend capture adapter. */
interface LogContextCapture extends AutoCloseable {
    void uninstall();

    @Override
    default void close() { uninstall(); }
}
