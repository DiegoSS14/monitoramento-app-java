package dev.logcontext.monitor.integration;

import dev.logcontext.monitor.MonitorApplication;
import dev.logcontext.monitor.integration.application.*;
import dev.logcontext.protocol.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import java.nio.file.Path;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

class StarterRealHttpTest {
    @TempDir Path temp;
    private static final String TOKEN = "synthetic-integration-credential-for-testing-only";
    @SpringBootConfiguration @EnableAutoConfiguration
    static class TargetFixture { }
    @Test void twoRealServletTargetsRegisterAndExposeOnlySanitizedEvents() throws Exception {
        int port;
        try (ServerSocket socket = new ServerSocket(0)) { port = socket.getLocalPort(); }
        try (var monitor = new SpringApplicationBuilder(MonitorApplication.class).run(
                "--server.port=" + port, "--server.address=127.0.0.1", "--spring.datasource.url=jdbc:h2:file:" + temp.resolve("monitor").toString().replace('\\','/'),
                "--monitor.integration.token=" + TOKEN, "--spring.main.banner-mode=off")) {
            try (var first = target(port, "orders"); var second = target(port, "orders")) {
                IntegrationUseCases service = monitor.getBean(IntegrationUseCases.class);
                await().atMost(Duration.ofSeconds(8)).untilAsserted(() -> {
                    assertThat(service.listApplications()).hasSize(1);
                    assertThat(service.listApplications().getFirst().instances()).hasSize(2);
                });
                StarterInfoClient reader = monitor.getBean(StarterInfoClient.class);
                int targetPort = ((ServletWebServerApplicationContext)first).getWebServer().getPort();
                String endpoint = "http://127.0.0.1:" + targetPort + "/log-context/v1";
                InfoResponse info = reader.info(endpoint);
                assertThat(info.applicationId()).isEqualTo(service.listApplications().getFirst().id());
                ch.qos.logback.classic.Logger fixtureLogger = (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger("fixture.orders");
                boolean previousAdditive = fixtureLogger.isAdditive();
                fixtureLogger.setAdditive(false);
                var root = ((ch.qos.logback.classic.LoggerContext) org.slf4j.LoggerFactory.getILoggerFactory()).getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
                root.iteratorForAppenders().forEachRemaining(appender -> {
                    if (appender.getName().equals("logcontext-capture")) fixtureLogger.addAppender(appender);
                });
                fixtureLogger.warn("password=synthetic-secret CPF=12345678900 user@example.test jdbc:h2:secret");
                fixtureLogger.detachAppender("logcontext-capture");
                fixtureLogger.setAdditive(previousAdditive);
                int secondPort = ((ServletWebServerApplicationContext)second).getWebServer().getPort();
                String secondEndpoint = "http://127.0.0.1:" + secondPort + "/log-context/v1";
                EventBatchResponse events = reader.events(secondEndpoint, reader.info(secondEndpoint).instanceId(), 0, 25);
                assertThat(events.events()).isNotEmpty().allSatisfy(event -> {
                    assertThat(event.policyVersion()).isEqualTo("detailed-v1");
                    assertThat(event.message()).doesNotContain("synthetic-secret", "12345678900", "user@example.test", "jdbc:h2:secret")
                            .contains("[REDACTED:CONNECTION]");
                    assertThat(event.logger()).isEqualTo("fixture.orders");
                });
                assertThat(events.nextCursor()).isEqualTo(events.events().getLast().sequence());
                HttpClient http = HttpClient.newHttpClient();
                assertThat(http.send(HttpRequest.newBuilder(URI.create(endpoint + "/info")).GET().build(), HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(401);
                var page = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/applications")).GET().build(), HttpResponse.BodyHandlers.ofString());
                assertThat(page.statusCode()).isEqualTo(200);
                assertThat(page.body()).contains("Conectada").doesNotContain(TOKEN);
            }
        }
    }
    private ConfigurableApplicationContext target(int monitorPort, String key) {
        return new SpringApplicationBuilder(TargetFixture.class).run("--server.port=0", "--server.address=127.0.0.1",
                "--spring.application.name=" + key, "--logcontext.enabled=true", "--logcontext.application-id=" + key,
                "--logcontext.base-package=com.example.orders", "--logcontext.integration-token=" + TOKEN,
                "--logcontext.monitor-url=http://127.0.0.1:" + monitorPort,
                "--spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration,org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration,org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration,org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration,org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration",
                "--spring.main.banner-mode=off");
    }
}
