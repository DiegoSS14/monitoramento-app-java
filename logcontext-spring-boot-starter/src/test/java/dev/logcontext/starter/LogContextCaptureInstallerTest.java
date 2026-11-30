package dev.logcontext.starter;

import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import static org.assertj.core.api.Assertions.assertThat;

class LogContextCaptureInstallerTest {
    @Test
    void recognizesActiveLogbackProvider() {
        assertThat(LogContextCaptureInstaller.backendFor(LoggerFactory.getILoggerFactory().getClass()))
                .isEqualTo(LogContextCaptureInstaller.Backend.LOGBACK);
        assertThat(LogContextCaptureInstaller.backendForName("custom.LogbackFactory", true))
                .isEqualTo(LogContextCaptureInstaller.Backend.LOGBACK);
    }

    @Test
    void recognizesLog4j2ProviderByItsSpecificSlf4jFactory() {
        assertThat(LogContextCaptureInstaller.backendForName("org.apache.logging.slf4j.Log4jLoggerFactory"))
                .isEqualTo(LogContextCaptureInstaller.Backend.LOG4J2);
    }

    @Test
    void installsActiveProviderRatherThanOnlyRecognizingItsName() {
        LogContextState state = new LogContextState("test", "dev.example", false);
        EventBuffer buffer = new EventBuffer(state.instanceId(), 10, 64 * 1024);
        try (LogContextCapture capture = LogContextCaptureInstaller.install(buffer, state, "WARN")) {
            LoggerFactory.getLogger("dev.example.Installer").warn("synthetic-installer");
            assertThat(buffer.batch(state.applicationId(), 0, 25, state.instanceId()).events())
                    .extracting(item -> item.message()).containsExactly("synthetic-installer");
        }
    }

    @Test
    void doesNotGuessUnknownLoggingProviders() {
        assertThat(LogContextCaptureInstaller.backendForName("com.example.CustomLoggerFactory"))
                .isEqualTo(LogContextCaptureInstaller.Backend.UNSUPPORTED);
    }
}
