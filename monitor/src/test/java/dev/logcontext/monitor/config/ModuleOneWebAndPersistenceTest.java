package dev.logcontext.monitor.config;

import dev.logcontext.monitor.MonitorApplication;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.hamcrest.Matchers;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(classes = MonitorApplication.class)
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ModuleOneWebAndPersistenceTest {

    private static final Path DATABASE_DIRECTORY = createDatabaseDirectory();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @DynamicPropertySource
    static void configureDatabase(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> "jdbc:h2:file:"
                + DATABASE_DIRECTORY.resolve("monitor") + ";DB_CLOSE_ON_EXIT=FALSE");
    }

    @Test
    void contextStartsAndFlywayCreatesOnlyInstallationMarker() {
        assertThat(jdbcTemplate.queryForObject(
                "SELECT marker FROM monitor_installation WHERE installation_key = 'baseline'", String.class))
                .isEqualTo("monitor-installation-v1");
    }

    @Test
    void homeRedirectsToIncidentDashboard() throws Exception {
        mockMvc.perform(get("/").header("Host", "localhost:8080"))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().string("Location", "/incidents"));
    }

    @Test
    void cssIsServedWithSecurityHeaders() throws Exception {
        mockMvc.perform(get("/css/app.css").header("Host", "127.0.0.1:8080"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/css"))
                .andExpect(header().string("Content-Security-Policy",
                        Matchers.containsString("default-src 'self'")))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Referrer-Policy", "same-origin"));
    }

    @Test
    void postWithoutCsrfTokenIsForbidden() throws Exception {
        mockMvc.perform(post("/__test/csrf").header("Host", "localhost:8080"))
                .andExpect(status().isForbidden());
    }

    @Test
    void sameOriginMutationWithCsrfTokenIsAccepted() throws Exception {
        mockMvc.perform(post("/__test/csrf")
                        .header("Host", "localhost:8080")
                        .header("Origin", "http://localhost:8080")
                        .with(csrf()))
                .andExpect(status().isNoContent());
    }

    @Test
    void incidentFragmentRouteRendersOnlyResultsSection() throws Exception {
        mockMvc.perform(get("/incidents/fragment").header("Host", "localhost:8080"))
                .andExpect(status().isOk())
                .andExpect(content().string(Matchers.containsString("id=\"incident-results\"")))
                .andExpect(content().string(Matchers.not(Matchers.containsString("<html"))));
    }

    @Test
    void incidentDashboardRendersEmptyApplicationSelectionAndSafeActions() throws Exception {
        mockMvc.perform(get("/incidents").header("Host", "localhost:8080"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/html"))
                .andExpect(content().string(Matchers.containsString("Nenhuma aplicação disponível")))
                .andExpect(content().string(Matchers.containsString("Adicionar aplicação")))
                .andExpect(content().string(Matchers.containsString("/js/incidents.js")));
    }

    @Test
    void incidentDashboardRendersWhenAnApplicationIsAvailable() throws Exception {
        java.util.UUID applicationId = java.util.UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO monitored_application(id,name,base_package,parser_id,enabled,created_at,updated_at,version,configuration_revision) VALUES (?,?,?,?,?,?,?,?,?)",
                applicationId, "Aplicação de teste", "org.example", "java-spring", true,
                java.time.Instant.now(), java.time.Instant.now(), 0, 1);
        jdbcTemplate.update("INSERT INTO log_source(id,application_id,source_type,root_id,relative_path,initial_position,state,configured,revision) VALUES (?,?,?,?,?,?,?,?,?)",
                java.util.UUID.randomUUID(), applicationId, "FILE", "root", "service.log", "END", "WAITING_FILE", true, 1);

        mockMvc.perform(get("/incidents").header("Host", "localhost:8080")
                        .param("applicationId", applicationId.toString()))
                .andExpect(status().isOk())
                .andExpect(content().string(Matchers.containsString("Aplicação de teste")))
                .andExpect(content().string(Matchers.containsString("Aguardando arquivo")));
    }

    @Test
    void incidentStatusMutationRequiresCsrf() throws Exception {
        mockMvc.perform(post("/incidents/{id}/status", java.util.UUID.randomUUID())
                        .header("Host", "localhost:8080")
                        .header("Origin", "http://localhost:8080")
                        .param("applicationId", java.util.UUID.randomUUID().toString())
                        .param("expectedStatus", "OPEN")
                        .param("expectedOccurrenceCount", "1")
                        .param("expectedLastSeen", "2026-01-01T00:00:00Z")
                        .param("status", "RESOLVED"))
                .andExpect(status().isForbidden());
    }

    @Test
    void hostAndCrossOriginMutationsAreRejectedWithoutReflectingHeaders() throws Exception {
        mockMvc.perform(get("/").header("Host", "attacker.example"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(Matchers.not(Matchers.containsString("attacker.example"))));

        mockMvc.perform(get("/").header("Host", "localhost:8081"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/__test/csrf")
                        .header("Host", "localhost:8080")
                        .header("Origin", "http://attacker.example:8080"))
                .andExpect(status().isForbidden())
                .andExpect(content().string(Matchers.not(Matchers.containsString("attacker.example"))));

        mockMvc.perform(post("/__test/csrf")
                        .header("Host", "localhost:8080")
                        .header("Origin", "null")
                        .with(csrf()))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/__test/csrf")
                        .header("Host", "localhost:8080")
                        .header("Origin", "http://localhost:8080"))
                .andExpect(status().isForbidden());
    }

    private static Path createDatabaseDirectory() {
        try {
            return Files.createTempDirectory("monitor-m1-test-");
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }
}
