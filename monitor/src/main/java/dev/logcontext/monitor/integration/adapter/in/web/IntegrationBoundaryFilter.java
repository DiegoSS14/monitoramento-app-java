package dev.logcontext.monitor.integration.adapter.in.web;

import dev.logcontext.monitor.integration.application.IntegrationProperties;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** Token-only authentication before bounded body decoding, on exact machine routes. */
public final class IntegrationBoundaryFilter extends OncePerRequestFilter {
    private final IntegrationProperties properties;
    public IntegrationBoundaryFilter(IntegrationProperties properties) { this.properties = properties; }
    public static boolean machineRoute(HttpServletRequest request) {
        return "POST".equals(request.getMethod()) && (request.getRequestURI().equals("/integrations/v1/registrations")
                || request.getRequestURI().equals("/integrations/v1/heartbeats"));
    }
    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                               FilterChain chain) throws IOException, ServletException {
        if (!machineRoute(request)) { chain.doFilter(request, response); return; }
        String expected = properties.getToken(); String header = request.getHeader("Authorization");
        if (expected == null || expected.length() < 32 || expected.length() > 512 || header == null || header.length() > 1024
                || !MessageDigest.isEqual(("Bearer " + expected).getBytes(StandardCharsets.UTF_8), header.getBytes(StandardCharsets.UTF_8))) {
            response.setStatus(401); return;
        }
        byte[] body = request.getInputStream().readNBytes(256 * 1024 + 1);
        if (body.length > 256 * 1024) { response.setStatus(413); return; }
        chain.doFilter(new HttpServletRequestWrapper(request) {
            @Override public int getContentLength() { return body.length; }
            @Override public long getContentLengthLong() { return body.length; }
            @Override public ServletInputStream getInputStream() {
                ByteArrayInputStream stream = new ByteArrayInputStream(body);
                return new ServletInputStream() {
                    public int read() { return stream.read(); }
                    public boolean isFinished() { return stream.available() == 0; }
                    public boolean isReady() { return true; }
                    public void setReadListener(ReadListener listener) { throw new UnsupportedOperationException(); }
                };
            }
        }, response);
    }
}
