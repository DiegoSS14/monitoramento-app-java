package dev.logcontext.monitor.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import dev.logcontext.monitor.integration.adapter.out.http.BoundedStarterClient;
import dev.logcontext.monitor.integration.application.IntegrationException;
import dev.logcontext.monitor.integration.application.IntegrationProperties;
import dev.logcontext.protocol.*;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class StarterCursorHttpTest {
    @Test void realClientSendsBootIdentityAtBootstrapAndOnEverySubsequentPage() throws Exception {
        UUID app = UUID.randomUUID(), instance = UUID.randomUUID();
        var mapper = new ObjectMapper().findAndRegisterModules();
        var query = new AtomicReference<String>();
        var response = new AtomicReference<>(batch(app, instance, List.of(event(app, instance, 1)), 1));
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/log-context/v1/events", exchange -> {
            String requestQuery = exchange.getRequestURI().getRawQuery();
            query.set(requestQuery);
            boolean validIdentity = requestQuery != null && requestQuery.contains("instanceId=" + instance);
            byte[] body = validIdentity ? mapper.writeValueAsBytes(response.get()) : "{}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(validIdentity ? 200 : 409, body.length);
            try (var output = exchange.getResponseBody()) { output.write(body); }
        });
        server.createContext("/log-context/v1/info", exchange -> {
            byte[] body = mapper.writeValueAsBytes(new InfoResponse(1, app, instance, "fixture", "org.example",
                    Instant.EPOCH, "1", List.of(), false));
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (var output = exchange.getResponseBody()) { output.write(body); }
        });
        server.start();
        try {
            String endpoint = "http://127.0.0.1:" + server.getAddress().getPort() + "/log-context/v1";
            var properties = new IntegrationProperties();
            properties.setToken("synthetic-test-token");
            var client = new BoundedStarterClient(properties, mapper);
            assertEquals(1, client.events(endpoint, 0, 1).nextCursor());
            assertTrue(query.get().contains("instanceId=" + instance));
            assertEquals(1, client.events(endpoint, instance, 0, 1).nextCursor());
            assertTrue(query.get().contains("after=0&limit=1"));
            response.set(batch(app, instance, List.of(event(app, instance, 2)), 2));
            assertEquals(2, client.events(endpoint, instance, 1, 1).nextCursor());
            assertTrue(query.get().contains("instanceId=" + instance));
            assertTrue(query.get().contains("after=1&limit=1"));
            String lastQuery = query.get();
            assertThrows(IllegalArgumentException.class, () -> client.events(endpoint, 1, 1));
            assertEquals(lastQuery, query.get());
            assertThrows(IntegrationException.class, () -> client.events(endpoint, UUID.randomUUID(), 0, 1));

            response.set(batch(app, UUID.randomUUID(), List.of(), 0));
            assertThrows(IntegrationException.class, () -> client.events(endpoint, instance, 0, 1));
            response.set(batch(app, instance, List.of(event(app, instance, 1), event(app, instance, 2)), 2));
            assertThrows(IntegrationException.class, () -> client.events(endpoint, instance, 0, 1));
            response.set(batch(app, instance, List.of(event(app, instance, 2), event(app, instance, 1)), 1));
            assertThrows(IntegrationException.class, () -> client.events(endpoint, instance, 0, 2));
            response.set(batch(app, instance, List.of(event(app, instance, 1)), 2));
            assertThrows(IntegrationException.class, () -> client.events(endpoint, instance, 0, 2));
            response.set(batch(app, instance, List.of(event(UUID.randomUUID(), instance, 1)), 1));
            assertThrows(IntegrationException.class, () -> client.events(endpoint, instance, 0, 2));
        } finally {
            server.stop(0);
        }
    }

    private EventBatchResponse batch(UUID app, UUID instance, List<EventSnapshot> events, long cursor) {
        return new EventBatchResponse(1, app, instance, events, 1, 2, cursor, false);
    }

    private EventSnapshot event(UUID app, UUID instance, long sequence) {
        return new EventSnapshot(1, app, instance, sequence, Instant.EPOCH, Severity.WARN,
                "[SUPPRESSED:LOGGER]", "[SUPPRESSED:MESSAGE]", List.of(), Set.of(), ProtocolV1.CONSERVATIVE_POLICY);
    }
}
