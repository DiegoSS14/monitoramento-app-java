package dev.logcontext.starter;

import com.sun.net.httpserver.HttpServer;
import dev.logcontext.protocol.RegistrationResponse;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import java.time.Duration;

class IntegrationClientTest {
    private static final String TOKEN = "synthetic-token-for-registration-tests-long";

    @Test
    void realHttpRegistrationRetriesAndConfirmsStableIdentity() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicInteger attempts = new AtomicInteger();
        CountDownLatch registered = new CountDownLatch(1);
        AtomicReference<String> authorization = new AtomicReference<>();
        AtomicReference<String> payload = new AtomicReference<>();
        LogContextState state = new LogContextState("test", "dev.example", false, "test-api");
        UUID monitorId = state.applicationId();
        server.createContext("/integrations/v1/registrations", exchange -> {
            try (exchange) {
                authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
                payload.set(new String(exchange.getRequestBody().readNBytes(256 * 1024 + 1), StandardCharsets.UTF_8));
                if (attempts.incrementAndGet() == 1) {
                    exchange.sendResponseHeaders(503, -1);
                } else {
                    byte[] response = ProtocolJson.bytes(new RegistrationResponse(
                            1, monitorId, state.instanceId(), true, false, "CONNECTED"));
                    exchange.sendResponseHeaders(200, response.length);
                    exchange.getResponseBody().write(response);
                    registered.countDown();
                }
            }
        });
        server.start();
        LogContextProperties properties = properties(server.getAddress().getPort());
        try (IntegrationClient client = new IntegrationClient(properties, state, 12345)) {
            client.start();
            assertThat(registered.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(state.applicationId()).isEqualTo(monitorId);
            assertThat(attempts).hasValue(2);
            assertThat(authorization.get()).isEqualTo("Bearer " + TOKEN);
            assertThat(payload.get()).contains("http://127.0.0.1:12345/log-context/v1", "\"applicationKey\":\"test-api\"")
                    .doesNotContain(TOKEN);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void offlineMonitorDoesNotBlockStartAndLaterRetryRegisters() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        CountDownLatch received = new CountDownLatch(1);
        LogContextState state = new LogContextState("test", "dev.example", false, "test-api");
        server.createContext("/integrations/v1/registrations", exchange -> {
            try (exchange) {
                exchange.getRequestBody().readNBytes(256 * 1024 + 1);
                exchange.sendResponseHeaders(503, -1);
                received.countDown();
            }
        });
        try (IntegrationClient client = new IntegrationClient(properties(server.getAddress().getPort()), state, 12345)) {
            client.start();
            assertThat(received.getCount()).isEqualTo(1);
            await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> assertThat(state.failureCount()).isPositive());
            server.start();
            assertThat(received.await(5, TimeUnit.SECONDS)).isTrue();
        } finally {
            server.stop(0);
        }
    }

    @Test
    void oversizedRegistrationResponseIsRejectedWithoutChangingIdentity() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        LogContextState state = new LogContextState("test", "dev.example", false, "test-api");
        UUID original = state.applicationId();
        server.createContext("/integrations/v1/registrations", exchange -> {
            try (exchange) {
                exchange.getRequestBody().readNBytes(256 * 1024 + 1);
                byte[] response = new byte[256 * 1024 + 1];
                exchange.sendResponseHeaders(200, response.length);
                exchange.getResponseBody().write(response);
            }
        });
        server.start();
        try (IntegrationClient client = new IntegrationClient(properties(server.getAddress().getPort()), state, 12345)) {
            client.start();
            await().atMost(Duration.ofSeconds(3)).untilAsserted(() -> assertThat(state.failureCount()).isPositive());
            assertThat(state.applicationId()).isEqualTo(original);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void doesNotFollowRedirectsToAnotherServer() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicInteger destinationCalls = new AtomicInteger();
        CountDownLatch redirect = new CountDownLatch(1);
        server.createContext("/integrations/v1/registrations", exchange -> {
            try (exchange) {
                exchange.getResponseHeaders().set("Location", "http://127.0.0.1:" + server.getAddress().getPort() + "/destination");
                exchange.sendResponseHeaders(302, -1);
                redirect.countDown();
            }
        });
        server.createContext("/destination", exchange -> {
            destinationCalls.incrementAndGet();
            exchange.close();
        });
        server.start();
        LogContextState state = new LogContextState("test", "dev.example", false, "test-api");
        try (IntegrationClient client = new IntegrationClient(properties(server.getAddress().getPort()), state, 12345)) {
            client.start();
            assertThat(redirect.await(3, TimeUnit.SECONDS)).isTrue();
        } finally {
            server.stop(0);
        }
        assertThat(destinationCalls).hasValue(0);
    }

    @Test
    void acceptsOnlyExplicitTargetsAndFixedPathsAndBoundsBackoff() {
        for (String url : List.of("http://127.1.2.3:8080", "http://127.0.0.1:0", "http://127.0.0.1",
                "http://user@127.0.0.1:8080", "http://127.0.0.1:8080?x=y", "http://127.0.0.1:8080#x",
                "https://127.0.0.1:8080", "http://host.docker.internal:8080", "http://127.0.0.1:8080/custom")) {
            assertThatThrownBy(() -> IntegrationClient.validateUrl(url, false, List.of()))
                    .isInstanceOf(IllegalArgumentException.class).hasMessage("Invalid integration endpoint");
        }
        assertThat(IntegrationClient.validateUrl("http://host.docker.internal:8090", false,
                List.of("host.docker.internal:8090")).getHost()).isEqualTo("host.docker.internal");
        assertThatThrownBy(() -> IntegrationClient.validateUrl("http://localhost:8080/log-context/v1/", true, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        for (int attempt = 0; attempt < 100; attempt++) {
            assertThat(IntegrationClient.retryDelayMillis(attempt)).isBetween(1000L, 60_000L);
        }
    }

    @Test
    void rejectsDuplicateFieldsQuotedBooleansAndTrailingGarbageWithoutAdoptingIdentity() throws Exception {
        for (String invalid : List.of("duplicate", "quoted", "trailing")) {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            LogContextState state = new LogContextState("test", "dev.example", false, "test-api");
            UUID original = state.applicationId();
            server.createContext("/integrations/v1/registrations", exchange -> {
                try (exchange) {
                    exchange.getRequestBody().readNBytes(256 * 1024 + 1);
                    String json = new String(ProtocolJson.bytes(new RegistrationResponse(
                            1, state.applicationId(), state.instanceId(), true, false, "CONNECTED")), StandardCharsets.UTF_8);
                    json = switch (invalid) {
                        case "duplicate" -> json.replace("\"schemaVersion\":1", "\"schemaVersion\":1,\"schemaVersion\":1");
                        case "quoted" -> json.replace("\"accepted\":true", "\"accepted\":\"true\"");
                        default -> json + "garbage";
                    };
                    byte[] response = json.getBytes(StandardCharsets.UTF_8);
                    exchange.sendResponseHeaders(200, response.length);
                    exchange.getResponseBody().write(response);
                }
            });
            server.start();
            try (IntegrationClient client = new IntegrationClient(properties(server.getAddress().getPort()), state, 12345)) {
                client.start();
                await().atMost(Duration.ofSeconds(3)).untilAsserted(() -> assertThat(state.failureCount()).isPositive());
                assertThat(state.applicationId()).isEqualTo(original);
            } finally {
                server.stop(0);
            }
        }
    }

    @Test
    void rejectsMonitorIdentityThatDiffersFromDeterministicApplicationIdentity() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        LogContextState state = new LogContextState("test", "dev.example", false, "test-api");
        UUID original = state.applicationId();
        server.createContext("/integrations/v1/registrations", exchange -> {
            try (exchange) {
                exchange.getRequestBody().readNBytes(256 * 1024 + 1);
                byte[] response = ProtocolJson.bytes(new RegistrationResponse(
                        1, UUID.randomUUID(), state.instanceId(), true, false, "CONNECTED"));
                exchange.sendResponseHeaders(200, response.length);
                exchange.getResponseBody().write(response);
            }
        });
        server.start();
        try (IntegrationClient client = new IntegrationClient(properties(server.getAddress().getPort()), state, 12345)) {
            client.start();
            await().atMost(Duration.ofSeconds(3)).untilAsserted(() -> assertThat(state.failureCount()).isPositive());
            assertThat(state.applicationId()).isEqualTo(original);
            assertThat(state.info().applicationId()).isEqualTo(original);
        } finally {
            server.stop(0);
        }
    }

    private static LogContextProperties properties(int port) {
        LogContextProperties properties = new LogContextProperties();
        properties.setApplicationId("test-api");
        properties.setIntegrationToken(TOKEN);
        properties.setMonitorUrl("http://127.0.0.1:" + port);
        return properties;
    }
}
