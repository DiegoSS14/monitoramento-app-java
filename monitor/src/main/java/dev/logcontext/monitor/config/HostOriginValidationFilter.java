package dev.logcontext.monitor.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Collections;
import java.util.Enumeration;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Rejects DNS-rebinding and cross-origin mutation requests without trusting proxy headers. */
final class HostOriginValidationFilter extends OncePerRequestFilter {

    private static final Pattern HOST_HEADER = Pattern.compile(
            "(?i)(localhost|127\\.0\\.0\\.1)(?::([0-9]{1,5}))?");
    private static final String INVALID_REQUEST = "Solicitação inválida.";
    private static final String FORBIDDEN_REQUEST = "Solicitação não permitida.";

    private final int configuredPort;
    private final java.util.Set<String> integrationHosts;

    HostOriginValidationFilter(int configuredPort) {
        this(configuredPort, "");
    }
    HostOriginValidationFilter(int configuredPort, String allowedHosts) {
        if (configuredPort < 1 || configuredPort > 65535) {
            throw new IllegalArgumentException("server.port deve estar entre 1 e 65535");
        }
        this.configuredPort = configuredPort;
        this.integrationHosts = java.util.Arrays.stream(allowedHosts.split(",")).map(String::trim)
                .filter(value -> value.matches("[a-zA-Z0-9.-]+:[0-9]{1,5}"))
                .map(value -> value.toLowerCase(Locale.ROOT)).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        if (!isAllowedHost(request)) {
            reject(response, HttpServletResponse.SC_BAD_REQUEST, INVALID_REQUEST);
            return;
        }

        if (isMutation(request.getMethod()) && hasHeader(request, "Origin")
                && !isSameOrigin(request)) {
            reject(response, HttpServletResponse.SC_FORBIDDEN, FORBIDDEN_REQUEST);
            return;
        }

        filterChain.doFilter(request, response);
    }

    private boolean isAllowedHost(HttpServletRequest request) {
        Enumeration<String> headers = request.getHeaders("Host");
        if (headers == null) {
            return false;
        }
        var values = Collections.list(headers);
        if (values.size() != 1) {
            return false;
        }
        if (dev.logcontext.monitor.integration.adapter.in.web.IntegrationBoundaryFilter.machineRoute(request)
                && !hasHeader(request, "Origin") && integrationHosts.contains(values.getFirst().toLowerCase(Locale.ROOT))) return true;

        Matcher matcher = HOST_HEADER.matcher(values.getFirst().trim());
        if (!matcher.matches()) {
            return false;
        }
        String port = matcher.group(2);
        return port == null ? configuredPort == 80 : validPort(port);
    }

    private boolean validPort(String portText) {
        try {
            return Integer.parseInt(portText) == configuredPort;
        } catch (NumberFormatException ignored) {
            return false;
        }
    }

    private boolean isSameOrigin(HttpServletRequest request) {
        Enumeration<String> headers = request.getHeaders("Origin");
        if (headers == null) {
            return false;
        }
        var values = Collections.list(headers);
        if (values.size() != 1) {
            return false;
        }

        try {
            URI origin = new URI(values.getFirst().trim());
            String host = origin.getHost();
            String requestHost = requestHost(request);
            return "http".equalsIgnoreCase(request.getScheme())
                    && !request.isSecure()
                    && "http".equalsIgnoreCase(origin.getScheme())
                    && origin.getRawUserInfo() == null
                    && origin.getRawQuery() == null
                    && origin.getRawFragment() == null
                    && (origin.getRawPath() == null || origin.getRawPath().isEmpty()
                        || "/".equals(origin.getRawPath()))
                    && host != null
                    && ("localhost".equals(host.toLowerCase(Locale.ROOT))
                        || "127.0.0.1".equals(host))
                    && host.equalsIgnoreCase(requestHost)
                    && effectivePort(origin) == configuredPort;
        } catch (URISyntaxException exception) {
            return false;
        }
    }

    private int effectivePort(URI origin) {
        if (origin.getPort() != -1) {
            return origin.getPort();
        }
        return "https".equalsIgnoreCase(origin.getScheme()) ? 443 : 80;
    }

    private String requestHost(HttpServletRequest request) {
        Enumeration<String> headers = request.getHeaders("Host");
        if (headers == null || !headers.hasMoreElements()) {
            return "";
        }
        Matcher matcher = HOST_HEADER.matcher(headers.nextElement().trim());
        return matcher.matches() ? matcher.group(1) : "";
    }

    private boolean hasHeader(HttpServletRequest request, String name) {
        Enumeration<String> values = request.getHeaders(name);
        return values != null && values.hasMoreElements();
    }

    private boolean isMutation(String method) {
        return "POST".equalsIgnoreCase(method) || "PUT".equalsIgnoreCase(method)
                || "PATCH".equalsIgnoreCase(method) || "DELETE".equalsIgnoreCase(method);
    }

    private void reject(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setCharacterEncoding("UTF-8");
        response.setContentType("text/plain");
        response.getWriter().write(message);
    }
}
