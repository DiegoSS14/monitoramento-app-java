package dev.logcontext.monitor.adapter.out.persistence;

import dev.logcontext.monitor.MonitorApplication;
import dev.logcontext.monitor.application.target.TargetApplicationUseCases;
import dev.logcontext.monitor.application.target.TargetApplicationUseCases.CreateApplication;
import dev.logcontext.monitor.application.target.TargetApplicationUseCases.SourceInput;
import dev.logcontext.monitor.core.model.InitialPosition;
import dev.logcontext.monitor.core.model.MonitoredApplication;
import dev.logcontext.monitor.core.model.SourceType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import java.nio.file.Path;
import java.net.ServerSocket;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class MonitoredApplicationFileRestartTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void applicationAndSourcesSurviveClosingAndRestartingContextWithSameFileDatabase() {
        Path logRoot = temporaryDirectory.resolve("logs");
        Path database = temporaryDirectory.resolve("monitor");
        try {
            java.nio.file.Files.createDirectory(logRoot);
        } catch (java.io.IOException exception) {
            throw new AssertionError("Could not create isolated temporary log root", exception);
        }
        String jdbcUrl = "jdbc:h2:file:" + database.toAbsolutePath().toString().replace('\\', '/')
                + ";DB_CLOSE_ON_EXIT=FALSE";
        int serverPort = availablePort();
        String[] properties = {
                "--spring.datasource.url=" + jdbcUrl,
                "--spring.main.banner-mode=off",
                "--server.address=127.0.0.1",
                "--server.port=" + serverPort,
                "--monitor.allowed-roots[0].id=restart-test",
                "--monitor.allowed-roots[0].path=" + logRoot.toAbsolutePath()
        };

        UUID applicationId;
        UUID sourceId;
        try (ConfigurableApplicationContext firstContext = startContext(properties)) {
            TargetApplicationUseCases useCases = firstContext.getBean(TargetApplicationUseCases.class);
            MonitoredApplication created = useCases.create(new CreateApplication("restart-check",
                    "dev.example.restart", "java-spring", List.of(new SourceInput(SourceType.FILE,
                    "restart-test", "service.log", InitialPosition.END, false))));
            applicationId = created.id();
            sourceId = created.sources().getFirst().id();
        }

        try (ConfigurableApplicationContext restartedContext = startContext(properties)) {
            TargetApplicationUseCases useCases = restartedContext.getBean(TargetApplicationUseCases.class);
            MonitoredApplication restored = useCases.findApplication(applicationId).orElseThrow();
            assertThat(restored.id()).isEqualTo(applicationId);
            assertThat(restored.name()).isEqualTo("restart-check");
            assertThat(restored.sources()).hasSize(1);
            assertThat(restored.sources().getFirst().id()).isEqualTo(sourceId);
            assertThat(restored.sources().getFirst().relativePath()).isEqualTo("service.log");
            assertThat(restored.sources().getFirst().rootId()).isEqualTo("restart-test");
            assertThat(restored.sources().getFirst().initialPosition()).isEqualTo(InitialPosition.END);
        }
    }

    private ConfigurableApplicationContext startContext(String[] properties) {
        return new SpringApplicationBuilder(MonitorApplication.class)
                .web(WebApplicationType.SERVLET)
                .run(properties);
    }

    private int availablePort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (java.io.IOException exception) {
            throw new AssertionError("Could not reserve isolated test port", exception);
        }
    }
}
