package dev.logcontext.monitor.integration;

import dev.logcontext.monitor.MonitorApplication;
import dev.logcontext.protocol.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

@SpringBootTest(classes=MonitorApplication.class, properties={"spring.datasource.url=jdbc:h2:mem:integration-boundary;DB_CLOSE_DELAY=-1", "monitor.integration.token=synthetic-token-32-characters-or-longer", "monitor.integration.allowed-inbound-hosts=monitor.local:8080"})
@AutoConfigureMockMvc
class IntegrationBoundaryTest {
    private static final String TOKEN = "synthetic-token-32-characters-or-longer";
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired JdbcTemplate jdbc;
    @Test void tokenOnlyRegistrationIsIdempotentAndDoesNotOverwriteDisabledEditedConfiguration() throws Exception {
        UUID instance = UUID.randomUUID(); Instant boot = Instant.now();
        var request = new RegistrationRequest(1,"boundary-app",instance,"<b>display</b>","com.example.boundary",boot,"http://127.0.0.1:8123/log-context/v1","1",List.of("events"));
        byte[] body = mapper.writeValueAsBytes(request);
        mvc.perform(post("/integrations/v1/registrations").header("Host","localhost:8080").contentType("application/json").content(body)).andExpect(status().isUnauthorized());
        for(int i=0;i<2;i++) mvc.perform(post("/integrations/v1/registrations").header("Host","localhost:8080").header("Authorization","Bearer "+TOKEN).contentType("application/json").content(body)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM integrated_application WHERE application_key='boundary-app'",Integer.class)).isEqualTo(1);
        UUID id = jdbc.queryForObject("SELECT id FROM integrated_application WHERE application_key='boundary-app'",UUID.class);
        mvc.perform(post("/applications/integrated/"+id+"/enabled").header("Host","localhost:8080").param("enabled","false").param("expectedVersion","0")).andExpect(status().isForbidden());
        mvc.perform(post("/applications/integrated/"+id+"/enabled").header("Host","localhost:8080").with(csrf()).param("enabled","false").param("expectedVersion","0")).andExpect(status().is3xxRedirection());
        var heartbeat = new HeartbeatRequest(1,"boundary-app",instance,boot,request.advertisedBaseUrl(),"1");
        mvc.perform(post("/integrations/v1/heartbeats").header("Host","localhost:8080").header("Authorization","Bearer "+TOKEN).contentType("application/json").content(mapper.writeValueAsBytes(heartbeat))).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT enabled FROM integrated_application WHERE id=?",Boolean.class,id)).isFalse();
        mvc.perform(get("/applications?applicationId="+id).header("Host","localhost:8080")).andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("&lt;b&gt;display&lt;/b&gt;")))
                .andExpect(result -> assertApplicationStyle(result.getResponse().getContentAsString(), id, false));
        mvc.perform(get("/applications/integrated/"+id+"/edit").header("Host","localhost:8080")).andExpect(status().isOk());
        long version = jdbc.queryForObject("SELECT version FROM integrated_application WHERE id=?",Long.class,id);
        mvc.perform(post("/applications/integrated/"+id+"/enabled").header("Host","localhost:8080").with(csrf())
                        .param("enabled","true").param("expectedVersion",Long.toString(version)))
                .andExpect(status().is3xxRedirection()).andExpect(flash().attributeExists("applicationStateMessage"));
        assertThat(jdbc.queryForObject("SELECT enabled FROM integrated_application WHERE id=?",Boolean.class,id)).isTrue();
        mvc.perform(get("/applications?applicationId="+id).header("Host","localhost:8080"))
                .andExpect(status().isOk())
                .andExpect(result -> assertApplicationStyle(result.getResponse().getContentAsString(), id, true));
        assertThat(jdbc.queryForList("SELECT COLUMN_NAME FROM INFORMATION_SCHEMA.COLUMNS WHERE TABLE_NAME IN ('INTEGRATED_APPLICATION','INTEGRATED_INSTANCE')",String.class)).noneMatch(c -> c.contains("TOKEN") || c.contains("MESSAGE") || c.contains("PAYLOAD"));
    }
    private static void assertApplicationStyle(String html, UUID id, boolean enabled) {
        var article = java.util.regex.Pattern.compile("<article[^>]*data-application-id=\"" + id + "\"[^>]*>").matcher(html);
        assertThat(article.find()).isTrue();
        assertThat(article.group()).contains("data-application-enabled=\"" + enabled + "\"");
        assertThat(article.group().contains("application-inactive")).isEqualTo(!enabled);
    }

    @Test void rejectsSsrfOversizedBodyOriginAndNonExactCsrfExemption() throws Exception {
        mvc.perform(post("/integrations/v1/registrations").header("Host","monitor.local:8080")).andExpect(status().isUnauthorized());
        mvc.perform(get("/applications").header("Host","monitor.local:8080")).andExpect(status().isBadRequest());
        byte[] request = mapper.writeValueAsBytes(new RegistrationRequest(1,"bad-url",UUID.randomUUID(),"bad","com.example.bad",Instant.now(),"http://169.254.169.254:80/log-context/v1","1",List.of()));
        mvc.perform(post("/integrations/v1/registrations").header("Host","localhost:8080").header("Authorization","Bearer "+TOKEN).contentType("application/json").content(request)).andExpect(status().isBadRequest());
        mvc.perform(post("/integrations/v1/registrations").header("Host","localhost:8080").header("Authorization","Bearer "+TOKEN).contentType("application/json").content(new byte[262145])).andExpect(status().isPayloadTooLarge());
        mvc.perform(post("/integrations/v1/registrations").header("Host","localhost:8080").header("Origin","http://attacker.example").header("Authorization","Bearer "+TOKEN).contentType("application/json").content(request)).andExpect(status().isForbidden());
        mvc.perform(post("/integrations/v1/anything").header("Host","localhost:8080").header("Authorization","Bearer "+TOKEN)).andExpect(status().isForbidden());
        mvc.perform(get("/applications/connect").header("Host","localhost:8080")).andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("LOGCONTEXT_INTEGRATION_TOKEN"))).andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(TOKEN))));
    }
}
