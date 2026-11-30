package dev.logcontext.starter;

import org.springframework.boot.web.context.WebServerInitializedEvent;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.context.event.EventListener;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationContext;

final class LogContextLifecycle implements DisposableBean {
    private final LogContextProperties properties;
    private final LogContextState state;
    private final EventBuffer buffer;
    private LogContextCapture appender;
    private IntegrationClient client;
    private boolean initialized;
    private int port;
    private ApplicationContext serverContext;

    LogContextLifecycle(LogContextProperties properties, LogContextState state,
                        EventBuffer buffer) {
        this.properties = properties;
        this.state = state;
        this.buffer = buffer;
    }

    @EventListener
    synchronized void serverInitialized(WebServerInitializedEvent event) {
        if (event.getApplicationContext().getServerNamespace() != null) return;
        port = event.getWebServer().getPort();
        serverContext = event.getApplicationContext();
    }

    @EventListener
    synchronized void ready(ApplicationReadyEvent event) {
        if (event.getApplicationContext() != serverContext || port < 1) return;
        if (initialized) return;
        initialized = true;
        if (state.configurationRequired()) return;
        try {
            client = new IntegrationClient(properties, state, port);
            appender = LogContextCaptureInstaller.install(buffer, state, properties.getMinimumLevel(),
                    event.getApplicationContext().getClassLoader());
            client.start();
        } catch (RuntimeException ignored) {
            state.configurationFailure();
            close();
        }
    }

    synchronized void close() {
        if (client != null) {
            client.close();
            client = null;
        }
        if (appender != null) {
            appender.uninstall();
            appender = null;
        }
    }

    @Override public void destroy() { close(); }
}
