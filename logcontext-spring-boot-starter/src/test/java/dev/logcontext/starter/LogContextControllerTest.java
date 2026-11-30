package dev.logcontext.starter;

import dev.logcontext.protocol.ConservativeEventSanitizer;
import dev.logcontext.protocol.Severity;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class LogContextControllerTest {
    private static final String TOKEN = "this-is-a-synthetic-test-token-value-long";

    @Test
    void protectsBothRoutesAndRejectsInvalidPagination() throws Exception {
        LogContextState state = new LogContextState("test", "dev.example", false);
        EventBuffer buffer = new EventBuffer(state.instanceId(), 10, 32 * 1024);
        buffer.add(new ConservativeEventSanitizer().sanitize(state.applicationId(), state.instanceId(),
                buffer.nextSequence(), Instant.EPOCH, Severity.WARN, List.of(), Set.of(), false));
        LogContextProperties properties = new LogContextProperties();
        properties.setIntegrationToken(TOKEN);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new LogContextController(properties, state, buffer)).build();

        mvc.perform(get("/log-context/v1/info")).andExpect(status().isUnauthorized());
        mvc.perform(get("/log-context/v1/events").header(HttpHeaders.AUTHORIZATION, "Bearer invalid"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/log-context/v1/info").header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
                .andExpect(status().isOk()).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
        mvc.perform(get("/log-context/v1/events").header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN)
                        .param("limit", "101"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/log-context/v1/events").header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN)
                         .param("after", "1"))
                 .andExpect(status().isConflict());
        mvc.perform(get("/log-context/v1/events").header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN)
                        .param("instanceId", UUID.randomUUID().toString()))
                .andExpect(status().isConflict());
        mvc.perform(get("/log-context/v1/events").header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN)
                        .param("instanceId", state.instanceId().toString()).param("after", "2"))
                .andExpect(status().isBadRequest());
    }
}
