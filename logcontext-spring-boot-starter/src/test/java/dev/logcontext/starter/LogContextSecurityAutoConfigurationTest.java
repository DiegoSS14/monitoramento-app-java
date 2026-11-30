package dev.logcontext.starter;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class LogContextSecurityAutoConfigurationTest {
    private static final String TOKEN = "synthetic-security-test-credential-only";
    private final WebApplicationContextRunner runner = new WebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(LogContextAutoConfiguration.class,
                    SecurityAutoConfiguration.class, UserDetailsServiceAutoConfiguration.class,
                    WebMvcAutoConfiguration.class, LogContextSecurityAutoConfiguration.class))
            .withPropertyValues("logcontext.enabled=true", "logcontext.application-id=synthetic",
                    "logcontext.base-package=dev.example", "logcontext.integration-token=" + TOKEN,
                    "spring.security.user.password=synthetic-host-password-test-only");

    @Test void hostAuthenticationAndCsrfRemainWhileIntegrationUsesOnlyItsCredential() {
        runner.withUserConfiguration(HostSecurity.class).run(context -> {
            assertThat(context).hasNotFailed().hasBean("logContextSecurityFilterChain").hasBean("hostChain");
            MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
            for (String path : new String[]{"/log-context/v1/info", "/log-context/v1/events"}) {
                mvc.perform(get(path)).andExpect(status().isUnauthorized());
                mvc.perform(get(path).with(user("host-user"))).andExpect(status().isUnauthorized());
                mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, "Bearer invalid"))
                        .andExpect(status().isUnauthorized());
                mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
                        .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"));
                mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN, "Bearer " + TOKEN))
                        .andExpect(status().isUnauthorized());
            }
            mvc.perform(get("/private").header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
                    .andExpect(status().isUnauthorized());
            mvc.perform(get("/private").with(user("host-user"))).andExpect(status().isOk());
            mvc.perform(post("/private").with(user("host-user"))).andExpect(status().isForbidden());
            for (String path : new String[]{"/log-context/v1/info/extra", "/log-context/v1/info/", "/log-context/v1/events-other"}) {
                mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
                        .andExpect(status().isUnauthorized());
            }
            mvc.perform(post("/log-context/v1/info").header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
                    .andExpect(status().isForbidden());
            mvc.perform(get("/ctx/log-context/v1/info").contextPath("/ctx")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN)).andExpect(status().isOk());
        });
    }

    @Test void bootDefaultHostChainIsNotSuppressedByIntegrationChain() {
        runner.run(context -> {
            assertThat(context).hasNotFailed().hasBean("defaultSecurityFilterChain")
                    .hasBean("logContextSecurityFilterChain");
            MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
            mvc.perform(get("/private").header("Accept", "application/json"))
                    .andExpect(status().isUnauthorized());
            mvc.perform(get("/log-context/v1/info").header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
                    .andExpect(status().isOk());
        });
    }

    @Test void optionalSecurityAbsentAndIntegrationDisabledDoNotCreateDedicatedChain() {
        runner.withClassLoader(new FilteredClassLoader("org.springframework.security"))
                .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean("logContextSecurityFilterChain"));
        runner.withPropertyValues("logcontext.enabled=false").withUserConfiguration(HostSecurity.class)
                .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean("logContextSecurityFilterChain")
                        .hasBean("hostChain"));
    }

    @Configuration(proxyBeanMethods = false)
    static class HostSecurity {
        @Bean SecurityFilterChain hostChain(HttpSecurity http) throws Exception {
            return http.authorizeHttpRequests(rules -> rules.anyRequest().authenticated())
                    .httpBasic(basic -> { }).build();
        }
        @Bean HostController hostController() { return new HostController(); }
    }
    @RestController static class HostController {
        @GetMapping("/private") String get() { return "private"; }
        @PostMapping("/private") String post() { return "private"; }
    }
}
