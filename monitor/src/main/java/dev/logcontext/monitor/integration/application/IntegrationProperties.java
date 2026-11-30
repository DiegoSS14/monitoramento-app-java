package dev.logcontext.monitor.integration.application;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Arrays;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

@ConfigurationProperties(prefix = "monitor.integration")
public class IntegrationProperties {
    private String token = "";
    private String allowedTargets = "";

    public String getToken() { return token; }
    public void setToken(String token) { this.token = token == null ? "" : token; }
    public String getAllowedTargets() { return allowedTargets; }
    public void setAllowedTargets(String allowedTargets) { this.allowedTargets = allowedTargets; }

    public boolean isAllowed(String host, int port) {
        if (port < 1 || port > 65535) return false;
        if (host.equals("localhost") || host.equals("127.0.0.1")) return true;
        Set<String> endpoints = Arrays.stream(allowedTargets == null ? new String[0] : allowedTargets.split(","))
                .map(String::trim).filter(value -> !value.isEmpty()).collect(Collectors.toSet());
        return endpoints.contains(host.toLowerCase(Locale.ROOT) + ":" + port);
    }
}
