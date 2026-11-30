package dev.logcontext.starter;

import java.util.Collections;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;

/** Reserves only the two token-authenticated GET routes, never the host's routes. */
@AutoConfiguration(afterName = {
        "dev.logcontext.starter.LogContextAutoConfiguration",
        "org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration"})
@ConditionalOnClass({HttpSecurity.class, SecurityFilterChain.class})
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(prefix = "logcontext", name = "enabled", havingValue = "true")
@ConditionalOnBean({LogContextProperties.class, SecurityFilterChain.class})
public class LogContextSecurityAutoConfiguration {
    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE)
    @ConditionalOnMissingBean(name = "logContextSecurityFilterChain")
    SecurityFilterChain logContextSecurityFilterChain(HttpSecurity http, LogContextProperties properties)
            throws Exception {
        http.securityMatcher(LogContextSecurityAutoConfiguration::integrationGet)
                .addFilterBefore(new IntegrationTokenFilter(properties), AuthorizationFilter.class)
                .authorizeHttpRequests(rules -> rules.anyRequest().access((authentication, context) ->
                        new AuthorizationDecision(validCredential(context.getRequest(), properties))))
                .securityContext(context -> context.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(cache -> cache.disable())
                .formLogin(login -> login.disable())
                .httpBasic(basic -> basic.disable())
                .logout(logout -> logout.disable())
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, failure) -> unauthorized(response))
                        .accessDeniedHandler((request, response, failure) -> unauthorized(response)));
        // CSRF remains enabled. Only exact GET routes match this chain.
        return http.build();
    }

    static boolean integrationGet(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return "GET".equals(request.getMethod())
                && ("/log-context/v1/info".equals(path) || "/log-context/v1/events".equals(path));
    }

    private static boolean validCredential(HttpServletRequest request, LogContextProperties properties) {
        var headers = Collections.list(request.getHeaders("Authorization"));
        return headers.size() == 1 && IntegrationAuthentication.authorized(
                properties.getIntegrationToken(), headers.getFirst());
    }

    private static void unauthorized(jakarta.servlet.http.HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        response.setContentType("application/json");
        response.setStatus(401);
    }
}
