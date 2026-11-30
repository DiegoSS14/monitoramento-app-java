package dev.logcontext.monitor.adapter.in.web;

import dev.logcontext.monitor.MonitorApplication;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(classes = MonitorApplication.class)
@AutoConfigureMockMvc
class IncidentContextControllerTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    static final UUID app = UUID.fromString("10000000-0000-0000-0000-000000000001");
    static final UUID incident = UUID.fromString("20000000-0000-0000-0000-000000000002");
    @DynamicPropertySource static void db(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> "jdbc:h2:mem:incident-context-test;DB_CLOSE_DELAY=-1");
    }

    @Test void exportsPlainMarkdownNoStoreAndChecksSelection() throws Exception {
        jdbc.update("INSERT INTO monitored_application(id,name,base_package,parser_id,enabled,created_at,updated_at,version,configuration_revision) VALUES (?,?,?,?,?,?,?,?,?)",
                app, "context-app", "org.example", "java-spring", true, java.time.Instant.EPOCH, java.time.Instant.EPOCH, 0, 1);
        jdbc.update("INSERT INTO incident(id,application_id,application_origin,monitored_application_id,fingerprint_version,fingerprint,root_exception_class,application_frame_class,application_frame_method,severity,status,occurrence_count,first_seen,last_seen,first_sample,last_sample) VALUES (?,?,?,?,?,?,?,?,?,?,'OPEN',1,?,?,?,?)",
                incident, app, "FILES", app, 1, "a".repeat(64), "org.example.Failure", "org.example.Service", "run",
                "ERROR", java.time.Instant.parse("2026-01-01T00:00:00Z"), java.time.Instant.parse("2026-01-01T00:00:00Z"), "{}", "{}");
        var sanitized = new dev.logcontext.monitor.application.ingestion.ConservativeSanitizer().sanitize(
                new dev.logcontext.monitor.core.model.ParsedLogEvent(dev.logcontext.monitor.core.model.EventOrigin.FILES,
                        new dev.logcontext.monitor.core.model.SourcePosition(UUID.randomUUID(), 1, "opaque", 0, 0, 10),
                        dev.logcontext.monitor.core.model.LogSeverity.ERROR, java.time.Instant.EPOCH, java.time.Instant.EPOCH,
                        "password=synthetic-secret", "at org.example.Service.run(Secret.java:42)", "org.example.Service",
                        "thread-1", java.util.List.of(new dev.logcontext.monitor.core.model.ExceptionCause("org.example.Failure",
                        java.util.List.of(new dev.logcontext.monitor.core.model.StackFrame("org.example.Service", "run", null, false, false)),
                        java.util.List.of(), false)), null, java.util.Set.of()));
        var objectMapper = new com.fasterxml.jackson.databind.ObjectMapper().registerModule(new com.fasterxml.jackson.datatype.jsr310.JavaTimeModule());
        jdbc.update("UPDATE incident SET first_sample=?,last_sample=? WHERE id=?",
                objectMapper.writeValueAsString(sanitized), objectMapper.writeValueAsString(sanitized), incident);
        mvc.perform(get("/incidents").param("applicationId", app.toString()).param("incidentId", incident.toString())
                        .header("Host", "localhost:8080"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("id=\"incident-inspection\"")))
                .andExpect(content().string(containsString("Copiar contexto para IA")))
                .andExpect(content().string(containsString("Ver primeira amostra")))
                .andExpect(content().string(not(containsString("synthetic-secret"))));
        mvc.perform(get("/incidents/{id}", incident).header("Host", "localhost:8080"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Voltar aos incidentes")));
        mvc.perform(get("/incidents/{id}/context", incident).header("Host", "localhost:8080"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(content().contentType("text/plain;charset=UTF-8"))
                .andExpect(content().string(containsString("Contexto para diagnóstico")))
                .andExpect(content().string(not(containsString("synthetic-secret"))))
                .andExpect(content().string(not(containsString("Secret.java"))));
        mvc.perform(get("/incidents/{id}/context", incident).param("applicationId", UUID.randomUUID().toString())
                        .header("Host", "localhost:8080"))
                .andExpect(status().isNotFound());
    }

    @Test void invalidIdAndMissingIncidentAreSafe() throws Exception {
        mvc.perform(get("/incidents/not-a-uuid/context").header("Host", "localhost:8080"))
                .andExpect(status().isBadRequest()).andExpect(content().string(not(containsString("not-a-uuid"))));
        mvc.perform(get("/incidents/{id}/context", UUID.randomUUID()).header("Host", "localhost:8080"))
                .andExpect(status().isNotFound());
    }
}
