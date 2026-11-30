package dev.logcontext.monitor.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import dev.logcontext.monitor.MonitorApplication;
import dev.logcontext.monitor.application.incident.IncidentDashboardService.SafeIncidentDetail;
import dev.logcontext.monitor.application.ingestion.IngestionCoordinator;
import dev.logcontext.monitor.application.ingestion.LogIngestionScheduler;
import dev.logcontext.monitor.core.model.IncidentPage;
import dev.logcontext.monitor.core.model.IncidentStatus;
import dev.logcontext.monitor.core.model.IngestionResult;
import dev.logcontext.monitor.core.model.SanitizedLogEvent.SanitizedCause;
import dev.logcontext.monitor.core.model.SanitizedLogEvent.SanitizedFrame;
import dev.logcontext.monitor.core.model.StarterCheckpoint;
import dev.logcontext.monitor.core.port.IncidentRepository;
import dev.logcontext.monitor.core.port.IngestionUnitOfWork;
import dev.logcontext.monitor.integration.application.IntegrationUseCases;
import dev.logcontext.monitor.integration.application.StarterInfoClient;
import dev.logcontext.protocol.CauseSnapshot;
import dev.logcontext.protocol.ConservativeEventSanitizer;
import dev.logcontext.protocol.EventBatchResponse;
import dev.logcontext.protocol.EventSnapshot;
import dev.logcontext.protocol.FrameSnapshot;
import dev.logcontext.protocol.RegistrationRequest;
import dev.logcontext.protocol.Severity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.aop.support.AopUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Protocol-snapshot E2E: real HTTP client -> coordinator -> transactional Spring UoW ->
 * file H2/Flyway -> secured MVC/Thymeleaf/context. This does NOT exercise Log4j2 capture.
 */
@SpringBootTest(classes = MonitorApplication.class, properties = {
        "server.port=8080", "monitor.ingestion.poll-interval-ms=10000",
        "monitor.ingestion.retention-cron=-", "logcontext.enabled=false"
})
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@ExtendWith(OutputCaptureExtension.class)
class StarterIngestionEndToEndTest {
    private static final String TOKEN = "synthetic-starter-ingestion-credential-test-only";
    private static final String PASSWORD = "synthetic-ingestion-password";
    private static final String EMAIL = "synthetic-customer@example.test";
    private static final String CPF = "12345678900";
    private static final String CONNECTION = "jdbc:postgresql://synthetic-db/orders";
    private static final Instant FIRST = Instant.parse("2026-11-29T10:00:00Z");
    private static final Instant SECOND = FIRST.plusSeconds(60);
    private static final Instant THIRD = SECOND.plusSeconds(60);

    @TempDir static Path databaseDirectory;
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;
    @Autowired IngestionCoordinator coordinator;
    @Autowired IngestionUnitOfWork work;
    @Autowired IncidentRepository incidents;
    @Autowired IntegrationUseCases integrations;
    @Autowired StarterInfoClient client;
    @Autowired LogIngestionScheduler scheduler;

    @DynamicPropertySource
    static void isolatedDatabase(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> "jdbc:h2:file:"
                + databaseDirectory.resolve("starter-ingestion").toString().replace('\\', '/')
                + ";DB_CLOSE_ON_EXIT=FALSE");
        registry.add("monitor.integration.token", () -> TOKEN);
    }

    @Test
    void laterPagesReachDashboardAndContextWithoutCountingReplayOrLeakingSecrets(CapturedOutput output)
            throws Exception {
        // No integration exists yet. close() synchronizes with any in-flight initial poll;
        // all later scheduled polls are paused, so only this test owns the writer/cursor.
        scheduler.close();
        assertThat(AopUtils.isAopProxy(work)).as("real transactional UoW, not a manually constructed adapter").isTrue();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM incident", Long.class)).isZero();

        UUID instance = UUID.randomUUID();
        try (StarterIngestionEndpoint endpoint = new StarterIngestionEndpoint(mapper, instance)) {
            var registration = integrations.register(new RegistrationRequest(1, "starter-ingestion-fixture",
                    instance, "Starter ingestion fixture", "com.example.orders", FIRST,
                    endpoint.url(), "1", List.of("events", "detailed-sanitization")), "Bearer " + TOKEN);
            UUID app = registration.applicationId();
            assertThat(integrations.ingestionTarget(app, instance).id()).isEqualTo(app);

            // Error without Throwable must survive as an incident, not just presence/heartbeat.
            EventSnapshot plainError = snapshot(app, instance, 1, FIRST, List.of());
            endpoint.publish(List.of(plainError));
            EventBatchResponse firstPage = consume(endpoint, app, instance);
            assertThat(firstPage.nextCursor()).isEqualTo(1);
            assertStored(app, instance, 1, 1, 1);
            UUID plainIncident = jdbc.queryForObject("SELECT id FROM incident WHERE root_exception_class IS NULL", UUID.class);
            assertThat(detail(app, plainIncident).occurrenceCount()).isEqualTo(1);
            assertContext(app, plainIncident);

            // A quiet poll must keep the cursor, then a later publication must still be read.
            EventBatchResponse quietPage = consume(endpoint, app, instance);
            assertThat(quietPage.events()).isEmpty();
            assertThat(quietPage.nextCursor()).isEqualTo(1);
            List<CauseSnapshot> causes = List.of(
                    new CauseSnapshot("java.lang.IllegalStateException",
                            List.of(new FrameSnapshot("com.example.orders.OrderService", "submit")), false),
                    new CauseSnapshot("java.lang.IllegalArgumentException",
                            List.of(new FrameSnapshot("com.example.orders.OrderValidator", "validate")), false));
            EventSnapshot exceptionError = snapshot(app, instance, 2, SECOND, causes);
            endpoint.publish(List.of(plainError, exceptionError));
            EventBatchResponse secondPage = consume(endpoint, app, instance);
            assertThat(secondPage.events()).extracting(EventSnapshot::sequence).containsExactly(2L);
            assertStored(app, instance, 2, 2, 2);
            UUID exceptionIncident = jdbc.queryForObject("SELECT id FROM incident WHERE root_exception_class=?",
                    UUID.class, "java.lang.IllegalArgumentException");
            SafeIncidentDetail beforeResolve = detail(app, exceptionIncident);
            assertThat(beforeResolve.rootExceptionClass()).isEqualTo("java.lang.IllegalArgumentException");
            // The current STARTER mapper preserves structural causes/frames but does not
            // select an application frame (it has no basePackage in its mapping contract).
            assertThat(beforeResolve.applicationFrameClass()).isNull();
            assertThat(beforeResolve.applicationFrameMethod()).isNull();
            var storedSample = incidents.findById(exceptionIncident).orElseThrow().lastSample();
            assertThat(storedSample).isNotNull();
            assertThat(storedSample.applicationFrameClass()).isNull();
            assertThat(storedSample.applicationFrameMethod()).isNull();
            assertThat(storedSample.causes()).containsExactly(
                    new SanitizedCause("java.lang.IllegalStateException",
                            List.of(new SanitizedFrame("com.example.orders.OrderService", "submit")), false),
                    new SanitizedCause("java.lang.IllegalArgumentException",
                            List.of(new SanitizedFrame("com.example.orders.OrderValidator", "validate")), false));
            assertThat(beforeResolve.firstSeen()).isEqualTo(SECOND);
            assertThat(beforeResolve.lastSeen()).isEqualTo(SECOND);
            assertContext(app, exceptionIncident);
            assertDashboardPagination(app, exceptionIncident, plainIncident);

            // The canonical coordinator rejects stale pages before writes (rather than
            // accepting a page whose sequences precede the persisted after cursor).
            assertThatThrownBy(() -> coordinator.consumeStarterBatch(app, instance, secondPage))
                    .isInstanceOf(IllegalArgumentException.class);
            assertStored(app, instance, 2, 2, 2);
            assertThat(detail(app, exceptionIncident).occurrenceCount()).isEqualTo(1);

            updateStatus(app, beforeResolve, "RESOLVED");
            assertThat(detail(app, exceptionIncident).status()).isEqualTo(IncidentStatus.RESOLVED);

            // Also exercise the UoW's idempotency gate itself, through the real proxy:
            // a retried already-safe event must neither count again nor reopen RESOLVED.
            var persisted = incidents.findById(exceptionIncident).orElseThrow();
            var safeReplay = persisted.lastSample();
            IngestionResult replay = work.commitStarter(app, persisted.fingerprint(), safeReplay,
                    safeReplay.starterPosition(), new StarterCheckpoint(app, instance, 2), true);
            assertThat(replay.outcome()).isEqualTo(IngestionResult.Outcome.REPLAY);
            assertThat(detail(app, exceptionIncident).status()).isEqualTo(IncidentStatus.RESOLVED);
            assertStored(app, instance, 2, 2, 2);

            // Same structural failure at a new sequence/time is a genuine recurrence.
            EventSnapshot recurrence = snapshot(app, instance, 3, THIRD, causes);
            endpoint.publish(List.of(plainError, exceptionError, recurrence));
            assertThat(consume(endpoint, app, instance).events()).extracting(EventSnapshot::sequence).containsExactly(3L);
            assertStored(app, instance, 3, 2, 3);
            SafeIncidentDetail reopened = detail(app, exceptionIncident);
            assertThat(reopened.status()).isEqualTo(IncidentStatus.OPEN);
            assertThat(reopened.occurrenceCount()).isEqualTo(2);
            assertThat(reopened.firstSeen()).isEqualTo(SECOND);
            assertThat(reopened.lastSeen()).isEqualTo(THIRD);

            // Reusing a previously valid status form must not resolve the reopened incident.
            updateStatus(app, beforeResolve, "RESOLVED");
            assertThat(detail(app, exceptionIncident).status()).isEqualTo(IncidentStatus.OPEN);
            assertContext(app, exceptionIncident);
            assertThatThrownBy(() -> coordinator.consumeStarterBatch(app, instance, firstPage))
                    .isInstanceOf(IllegalArgumentException.class);
            assertStored(app, instance, 3, 2, 3);

            assertThat(endpoint.queries).containsExactly(
                    "instanceId=" + instance + "&after=0&limit=1",
                    "instanceId=" + instance + "&after=1&limit=1",
                    "instanceId=" + instance + "&after=1&limit=1",
                    "instanceId=" + instance + "&after=2&limit=1");
            endpoint.responseBodies.forEach(this::assertNoSecrets);
            // H2 SCRIPT without a filename reads all logical persisted data, including CLOBs;
            // it does not write raw fixtures or create an export file.
            assertNoSecrets(String.join("\n", jdbc.query("SCRIPT", (rs, row) -> rs.getString(1))));
            assertNoSecrets(output.getAll());
        }
    }

    private EventSnapshot snapshot(UUID app, UUID instance, long sequence, Instant time, List<CauseSnapshot> causes) {
        EventSnapshot safe = new ConservativeEventSanitizer().sanitize(app, instance, sequence, time, Severity.ERROR,
                "com.example.orders.OrderService", "Order failed password=" + PASSWORD + " token=" + TOKEN
                        + " email=" + EMAIL + " CPF=" + CPF + " connection=" + CONNECTION,
                causes, Set.of(), false);
        assertThat(safe.policyVersion()).isEqualTo("detailed-v1");
        assertThat(safe.flags()).doesNotContain("SANITIZATION_FAILED");
        assertThat(safe.message()).contains("[REDACTED:");
        assertNoSecrets(safe.message());
        return safe;
    }

    private EventBatchResponse consume(StarterIngestionEndpoint endpoint, UUID app, UUID instance) {
        long after = work.starterCheckpoint(app, instance).sequence();
        EventBatchResponse page = client.events(endpoint.url(), instance, after, 1);
        coordinator.consumeStarterBatch(app, instance, page);
        return page;
    }

    private void assertStored(UUID app, UUID instance, long cursor, long incidents, long occurrences) {
        assertThat(work.starterCheckpoint(app, instance)).isEqualTo(new StarterCheckpoint(app, instance, cursor));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM starter_checkpoint", Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM incident", Long.class)).isEqualTo(incidents);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM incident_occurrence", Long.class)).isEqualTo(occurrences);
        assertThat(jdbc.queryForObject("SELECT SUM(occurrence_count) FROM incident", Long.class)).isEqualTo(occurrences);
        assertThat(jdbc.queryForList("SELECT DISTINCT origin FROM incident_occurrence", String.class)).containsExactly("STARTER");
    }

    private SafeIncidentDetail detail(UUID app, UUID incident) throws Exception {
        MvcResult result = mvc.perform(get("/incidents/{id}", incident).param("applicationId", app.toString())
                        .header("Host", "localhost:8080"))
                .andExpect(status().isOk()).andReturn();
        assertNoSecrets(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
        return (SafeIncidentDetail) result.getModelAndView().getModel().get("incident");
    }

    private void assertContext(UUID app, UUID incident) throws Exception {
        String context = mvc.perform(get("/incidents/{id}/context", incident).param("applicationId", app.toString())
                        .header("Host", "localhost:8080"))
                .andExpect(status().isOk()).andExpect(content().contentType("text/plain;charset=UTF-8"))
                .andExpect(header().string("Cache-Control", "no-store")).andReturn()
                .getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(context).contains("Contexto para diagnóstico", "[REDACTED:");
        assertNoSecrets(context);
        mvc.perform(get("/incidents/{id}/context", incident).param("applicationId", UUID.randomUUID().toString())
                        .header("Host", "localhost:8080"))
                .andExpect(status().isNotFound());
    }

    private void assertDashboardPagination(UUID app, UUID latest, UUID oldest) throws Exception {
        for (int page = 0; page < 2; page++) {
            MvcResult result = mvc.perform(get("/incidents").param("applicationId", app.toString())
                            .param("page", Integer.toString(page)).param("size", "1").header("Host", "localhost:8080"))
                    .andExpect(status().isOk()).andReturn();
            IncidentPage model = (IncidentPage) result.getModelAndView().getModel().get("page");
            assertThat(model.filteredTotal()).isEqualTo(2);
            assertThat(model.pageCount()).isEqualTo(2);
            assertThat(model.incidents()).extracting(incident -> incident.id())
                    .containsExactly(page == 0 ? latest : oldest);
            assertNoSecrets(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
        }
    }

    private void updateStatus(UUID app, SafeIncidentDetail snapshot, String replacement) throws Exception {
        MvcResult result = mvc.perform(post("/incidents/{id}/status", snapshot.id()).with(csrf())
                        .header("Host", "localhost:8080").header("Origin", "http://localhost:8080")
                        .param("workspace", "true")
                        .param("applicationId", app.toString()).param("expectedStatus", snapshot.status().name())
                        .param("expectedOccurrenceCount", Long.toString(snapshot.occurrenceCount()))
                        .param("expectedLastSeen", snapshot.lastSeen().toString()).param("status", replacement))
                .andExpect(status().is3xxRedirection()).andReturn();
        assertThat(result.getResponse().getRedirectedUrl()).isEqualTo("/incidents?page=0&size=25&applicationId=" + app
                + "&incidentId=" + snapshot.id() + "#incident-inspection");
        assertNoSecrets(result.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private void assertNoSecrets(String text) {
        assertThat(text).doesNotContain(TOKEN, PASSWORD, EMAIL, CPF, CONNECTION);
    }

    /** Only sanitized DTOs are retained/served; no appender or target application is simulated. */
    private static final class StarterIngestionEndpoint implements AutoCloseable {
        private final HttpServer server;
        private final AtomicReference<List<EventSnapshot>> published = new AtomicReference<>(List.of());
        private final List<String> queries = new CopyOnWriteArrayList<>();
        private final List<String> responseBodies = new CopyOnWriteArrayList<>();

        StarterIngestionEndpoint(ObjectMapper mapper, UUID instance) throws IOException {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/log-context/v1/events", exchange -> {
                try (exchange) {
                    if (!("Bearer " + TOKEN).equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
                        exchange.sendResponseHeaders(401, -1);
                        return;
                    }
                    String query = exchange.getRequestURI().getRawQuery();
                    queries.add(query == null ? "" : query);
                    if (query == null || !query.matches("instanceId=" + instance + "&after=[0-9]+&limit=1")) {
                        exchange.sendResponseHeaders(409, -1);
                        return;
                    }
                    long after = Long.parseLong(query.substring(query.indexOf("&after=") + 7, query.indexOf("&limit=")));
                    List<EventSnapshot> available = published.get();
                    List<EventSnapshot> page = available.stream().filter(event -> event.sequence() > after).limit(1).toList();
                    long next = page.isEmpty() ? after : page.getLast().sequence();
                    var batch = new EventBatchResponse(1, available.getFirst().applicationId(), instance, page,
                            available.getFirst().sequence(), available.getLast().sequence(), next, false);
                    byte[] body = mapper.writeValueAsBytes(batch);
                    responseBodies.add(new String(body, StandardCharsets.UTF_8));
                    exchange.getResponseHeaders().set("Content-Type", "application/json");
                    exchange.sendResponseHeaders(200, body.length);
                    exchange.getResponseBody().write(body);
                }
            });
            server.start();
        }

        String url() { return "http://127.0.0.1:" + server.getAddress().getPort() + "/log-context/v1"; }
        void publish(List<EventSnapshot> events) { published.set(List.copyOf(events)); }
        @Override public void close() { server.stop(0); }
    }
}
