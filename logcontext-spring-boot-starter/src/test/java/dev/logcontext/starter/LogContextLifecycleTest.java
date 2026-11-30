package dev.logcontext.starter;

import java.time.Duration;
import org.mockito.MockedStatic;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.web.context.WebServerInitializedEvent;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.boot.web.server.WebServer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.assertj.core.api.Assertions.assertThat;

class LogContextLifecycleTest {
    @Test
    void passesApplicationContextClassLoaderAndClosesCaptureOnlyOnce() {
        LogContextProperties properties = new LogContextProperties();
        properties.setApplicationId("test-api");
        properties.setIntegrationToken("synthetic-token-long-enough-for-testing");
        properties.setMonitorUrl("http://127.0.0.1:1");
        LogContextState state = new LogContextState("test", "dev.example", false, "test-api");
        EventBuffer buffer = new EventBuffer(state.instanceId(), 10, 8192);
        LogContextLifecycle lifecycle = new LogContextLifecycle(properties, state, buffer);
        ServletWebServerApplicationContext context = new ServletWebServerApplicationContext();
        ClassLoader applicationClassLoader = new ClassLoader(context.getClassLoader()) { };
        context.setClassLoader(applicationClassLoader);
        WebServer server = mock(WebServer.class);
        when(server.getPort()).thenReturn(12345);
        WebServerInitializedEvent initialized = mock(WebServerInitializedEvent.class);
        when(initialized.getApplicationContext()).thenReturn(context);
        when(initialized.getWebServer()).thenReturn(server);
        LogContextCapture capture = mock(LogContextCapture.class);
        try (MockedStatic<LogContextCaptureInstaller> installer = mockStatic(LogContextCaptureInstaller.class)) {
            installer.when(() -> LogContextCaptureInstaller.install(buffer, state, properties.getMinimumLevel(),
                    applicationClassLoader)).thenReturn(capture);
            lifecycle.serverInitialized(initialized);
            ApplicationReadyEvent ready = new ApplicationReadyEvent(new SpringApplication(), new String[0], context, Duration.ZERO);
            lifecycle.ready(ready);
            lifecycle.ready(ready);
            installer.verify(() -> LogContextCaptureInstaller.install(buffer, state, properties.getMinimumLevel(),
                    applicationClassLoader), times(1));
            lifecycle.close();
            lifecycle.destroy();
            verify(capture, times(1)).uninstall();
        } finally {
            lifecycle.close();
            context.close();
        }
    }

    @Test
    void validatesOnlyAfterReadyAndKeepsInvalidConfigurationSafe() {
        LogContextProperties properties = new LogContextProperties();
        properties.setApplicationId("test-api");
        properties.setIntegrationToken("synthetic-token-long-enough-for-testing");
        properties.setMonitorUrl("http://unapproved-host:8080");
        LogContextState state = new LogContextState("test", "dev.example", false, "test-api");
        EventBuffer buffer = new EventBuffer(state.instanceId(), 10, 8192);
        LogContextLifecycle lifecycle = new LogContextLifecycle(properties, state, buffer);
        ServletWebServerApplicationContext context = new ServletWebServerApplicationContext();
        WebServer server = mock(WebServer.class);
        when(server.getPort()).thenReturn(12345);
        WebServerInitializedEvent initialized = mock(WebServerInitializedEvent.class);
        when(initialized.getApplicationContext()).thenReturn(context);
        when(initialized.getWebServer()).thenReturn(server);
        lifecycle.serverInitialized(initialized);
        assertThat(state.configurationRequired()).isFalse();
        lifecycle.ready(new ApplicationReadyEvent(new SpringApplication(), new String[0], context, Duration.ZERO));
        assertThat(state.configurationRequired()).isTrue();
        assertThat(state.failureCount()).isEqualTo(1);
        lifecycle.destroy();
        context.close();
    }
}
