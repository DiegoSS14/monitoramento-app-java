package dev.logcontext.monitor.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.core.env.Environment;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;

@Configuration
@EnableConfigurationProperties(MonitorProperties.class)
public class MonitorSecurityConfiguration {

    @Bean
    UserDetailsService noLoginUserDetailsService() {
        return username -> {
            throw new UsernameNotFoundException("Autenticação desabilitada.");
        };
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, ServerPort serverPort,
            dev.logcontext.monitor.integration.application.IntegrationProperties integrationProperties,
            Environment environment) throws Exception {
        http
                .addFilterBefore(new HostOriginValidationFilter(serverPort.value(), environment.getProperty("monitor.integration.allowed-inbound-hosts", "")), CsrfFilter.class)
                .addFilterBefore(new dev.logcontext.monitor.integration.adapter.in.web.IntegrationBoundaryFilter(integrationProperties), CsrfFilter.class)
                .csrf(csrf -> csrf.ignoringRequestMatchers(dev.logcontext.monitor.integration.adapter.in.web.IntegrationBoundaryFilter::machineRoute))
                .authorizeHttpRequests(authorize -> authorize.anyRequest().permitAll())
                .formLogin(form -> form.disable())
                .httpBasic(basic -> basic.disable())
                .requestCache(cache -> cache.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
                .headers(headers -> headers
                        .contentSecurityPolicy(csp -> csp.policyDirectives(
                                "default-src 'self'; base-uri 'self'; form-action 'self'; "
                                        + "frame-ancestors 'none'; object-src 'none'; "
                                        + "script-src 'self'; style-src 'self'; img-src 'self' data:"))
                        .frameOptions(frame -> frame.deny())
                        .referrerPolicy(referrer -> referrer
                                // no-referrer can make browser form POSTs emit Origin: null.
                                // Keep same-origin validation strict and never send a referrer externally.
                                .policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.SAME_ORIGIN))
                        .permissionsPolicy(permissions -> permissions.policy(
                                "camera=(), microphone=(), geolocation=()")));
        // CSRF is intentionally left enabled with Spring Security's default repository and matcher.
        return http.build();
    }

    @Bean
    ServerPort serverPort(Environment environment) {
        return new ServerPort(environment.getRequiredProperty("server.port", Integer.class));
    }

    record ServerPort(int value) {
        ServerPort {
            if (value < 1 || value > 65535) {
                throw new IllegalArgumentException("server.port deve estar entre 1 e 65535");
            }
        }
    }
}
