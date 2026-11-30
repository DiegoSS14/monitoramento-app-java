package dev.logcontext.monitor.adapter.in.web;

import dev.logcontext.monitor.MonitorApplication;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.jdbc.core.JdbcTemplate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(classes = MonitorApplication.class)
@AutoConfigureMockMvc
class ApplicationsControllerTest {
    private static final Path ALLOWED_ROOT = createAllowedRoot();
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @DynamicPropertySource
    static void isolatedDatabase(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> "jdbc:h2:mem:applications-controller-test;DB_CLOSE_DELAY=-1");
        registry.add("monitor.allowed-roots[0].id", () -> "test-logs");
        registry.add("monitor.allowed-roots[0].path", ALLOWED_ROOT::toString);
    }

    @Test
    void mutationsRequireCsrfAndMalformedUuidIsAPlainBadRequest() throws Exception {
        mvc.perform(post("/applications").header("Host", "localhost:8080"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/applications?applicationId=not-a-uuid").header("Host", "localhost:8080"))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(not(containsString("not-a-uuid"))));
    }

    @Test
    void missingSelectedApplicationReturnsSafeNotFound() throws Exception {
        mvc.perform(get("/applications?applicationId=00000000-0000-0000-0000-000000000001")
                        .header("Host", "localhost:8080"))
                .andExpect(status().isNotFound())
                .andExpect(content().string(not(containsString("00000000"))));
    }

    @Test
    void createPostWithCsrfUsesPostRedirectGet() throws Exception {
        var response = mvc.perform(post("/applications")
                        .header("Host", "localhost:8080")
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf())
                        .param("name", "orders")
                        .param("basePackage", "dev.example.orders")
                        .param("parserId", "java-spring")
                        .param("sources[0].type", "FILE")
                        .param("sources[0].rootId", "test-logs")
                        .param("sources[0].relativePath", "service.log")
                        .param("sources[0].initialPosition", "END"))
                .andExpect(status().is3xxRedirection())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .redirectedUrlPattern("/incidents?applicationId=*")).andReturn();
        String selectedUrl = response.getResponse().getRedirectedUrl();
        mvc.perform(get(selectedUrl).header("Host", "localhost:8080"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .view().name("incidents/list"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .model().attribute("selectedApplicationId", UUID.fromString(
                                selectedUrl.substring(selectedUrl.indexOf('=') + 1))))
                .andExpect(content().string(containsString("orders")));
    }

    @Test
    void enabledTogglePersistsAndRendersInactiveStyleThenRestoresActiveStyle() throws Exception {
        mvc.perform(post("/applications").header("Host", "localhost:8080")
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf())
                        .param("name", "toggle-visual").param("basePackage", "dev.example.toggle")
                        .param("parserId", "java-spring").param("sources[0].type", "FILE")
                        .param("sources[0].rootId", "test-logs").param("sources[0].relativePath", "toggle.log")
                        .param("sources[0].initialPosition", "END"))
                .andExpect(status().is3xxRedirection());
        UUID id = jdbc.queryForObject("SELECT id FROM monitored_application WHERE name = 'toggle-visual'", UUID.class);
        for (boolean enabled : new boolean[]{false, true}) {
            long version = jdbc.queryForObject("SELECT version FROM monitored_application WHERE id = ?", Long.class, id);
            mvc.perform(post("/applications/" + id + "/enabled").header("Host", "localhost:8080")
                            .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf())
                            .param("enabled", Boolean.toString(enabled)).param("expectedVersion", Long.toString(version)))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash()
                            .attributeExists("applicationStateMessage"));
            assertThat(jdbc.queryForObject("SELECT enabled FROM monitored_application WHERE id = ?", Boolean.class, id))
                    .isEqualTo(enabled);
            mvc.perform(get("/applications").param("applicationId", id.toString()).header("Host", "localhost:8080"))
                    .andExpect(status().isOk())
                    .andExpect(result -> {
                        var article = java.util.regex.Pattern.compile("<article[^>]*data-application-id=\"" + id
                                + "\"[^>]*>").matcher(result.getResponse().getContentAsString());
                        assertThat(article.find()).isTrue();
                        assertThat(article.group()).contains("data-application-enabled=\"" + enabled + "\"");
                        assertThat(article.group().contains("application-inactive")).isEqualTo(!enabled);
                    });
        }
    }

    @Test
    void newApplicationPageRendersConfiguredRootAliasButNeverHostPathOrDisplayPath() throws Exception {
        mvc.perform(get("/applications/new").header("Host", "localhost:8080"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .view().name("applications/form"))
                .andExpect(content().string(containsString("test-logs")))
                .andExpect(content().string(not(containsString("Raiz configurada"))))
                .andExpect(content().string(not(containsString(ALLOWED_ROOT.toString()))));
    }

    @Test
    void massAssignmentFieldsAreIgnoredAndSpringCheckboxMarkerStillBinds() throws Exception {
        mvc.perform(post("/applications")
                        .header("Host", "localhost:8080")
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf())
                        .param("name", "checkbox-test")
                        .param("basePackage", "dev.example.checkbox")
                        .param("parserId", "java-spring")
                        .param("version", "0")
                        .param("enabled", "false")
                        .param("class.module.classLoader", "attacker")
                        .param("sources[0].type", "FILE")
                        .param("sources[0].rootId", "test-logs")
                        .param("sources[0].relativePath", "service.log")
                        .param("sources[0].initialPosition", "BEGINNING")
                        .param("sources[0].initialPositionExplicit", "true")
                        .param("_sources[0].initialPositionExplicit", "on"))
                .andExpect(status().is3xxRedirection());

        UUID id = jdbc.queryForObject("SELECT id FROM monitored_application WHERE name = 'checkbox-test'", UUID.class);
        long version = jdbc.queryForObject("SELECT version FROM monitored_application WHERE id = ?", Long.class, id);
        mvc.perform(post("/applications/" + id + "/enabled").header("Host", "localhost:8080")
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf())
                        .param("enabled", "false").param("expectedVersion", Long.toString(version)))
                .andExpect(status().is3xxRedirection());
        version = jdbc.queryForObject("SELECT version FROM monitored_application WHERE id = ?", Long.class, id);
        mvc.perform(post("/applications/" + id)
                        .header("Host", "localhost:8080")
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf())
                         .param("name", "checkbox-edited")
                         .param("basePackage", "dev.example.checkbox")
                         .param("parserId", "java-spring")
                         .param("version", Long.toString(version))
                        .param("enabled", "false")
                        .param("class.module.classLoader", "attacker")
                        .param("sources[0].type", "FILE")
                        .param("sources[0].rootId", "test-logs")
                        .param("sources[0].relativePath", "service.log")
                        .param("sources[0].initialPosition", "BEGINNING")
                        .param("sources[0].initialPositionExplicit", "true")
                        .param("_sources[0].initialPositionExplicit", "on"))
                .andExpect(status().is3xxRedirection());

        assertThat(jdbc.queryForObject("SELECT enabled FROM monitored_application WHERE name = 'checkbox-edited'",
                Boolean.class)).isFalse();
        assertThat(jdbc.queryForObject("SELECT initial_position FROM log_source WHERE application_id = ?",
                String.class, id)).isEqualTo("BEGINNING");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM monitored_application WHERE name = 'checkbox-test'",
                Integer.class)).isZero();
    }

    @Test
    void archivedSourcesAreNotIncludedInEditForm() throws Exception {
        mvc.perform(post("/applications")
                        .header("Host", "localhost:8080")
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf())
                        .param("name", "source-archive-ui")
                        .param("basePackage", "dev.example.archiveui")
                        .param("parserId", "java-spring")
                        .param("sources[0].type", "FILE")
                        .param("sources[0].rootId", "test-logs")
                        .param("sources[0].relativePath", "retained.log")
                        .param("sources[0].initialPosition", "END")
                        .param("sources[1].type", "FILE")
                        .param("sources[1].rootId", "test-logs")
                        .param("sources[1].relativePath", "archived.log")
                        .param("sources[1].initialPosition", "END"))
                .andExpect(status().is3xxRedirection());

        UUID id = jdbc.queryForObject("SELECT id FROM monitored_application WHERE name = 'source-archive-ui'", UUID.class);
        UUID archivedSourceId = jdbc.queryForObject("SELECT id FROM log_source WHERE application_id = ? "
                + "AND relative_path = 'archived.log'", UUID.class, id);
        long version = jdbc.queryForObject("SELECT version FROM monitored_application WHERE id = ?", Long.class, id);
        mvc.perform(post("/applications/" + id + "/enabled").header("Host", "localhost:8080")
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf())
                        .param("enabled", "false").param("expectedVersion", Long.toString(version)))
                .andExpect(status().is3xxRedirection());
        version = jdbc.queryForObject("SELECT version FROM monitored_application WHERE id = ?", Long.class, id);
        mvc.perform(post("/applications/" + id)
                        .header("Host", "localhost:8080")
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf())
                        .param("name", "source-archive-ui")
                        .param("basePackage", "dev.example.archiveui")
                        .param("parserId", "java-spring")
                        .param("version", Long.toString(version))
                        .param("sources[0].type", "FILE")
                        .param("sources[0].rootId", "test-logs")
                        .param("sources[0].relativePath", "retained.log")
                        .param("sources[0].initialPosition", "END"))
                .andExpect(status().is3xxRedirection());

        assertThat(jdbc.queryForObject("SELECT configured FROM log_source WHERE id = ?", Boolean.class,
                archivedSourceId)).isFalse();
        mvc.perform(get("/applications/" + id + "/edit").header("Host", "localhost:8080"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .model().attribute("applicationForm", org.hamcrest.Matchers.hasProperty("sources",
                                org.hamcrest.Matchers.hasSize(1))))
                .andExpect(content().string(not(containsString("archived.log"))));
    }

    private static Path createAllowedRoot() {
        try {
            return Files.createTempDirectory("applications-web-test-");
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }
}
