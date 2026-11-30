package dev.logcontext.starter;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.core.Ordered;
import static org.assertj.core.api.Assertions.assertThat;

class IntegrationTokenFilterTest {
    private static final String TOKEN = "synthetic-integration-token-for-unit-tests";

    @Test
    void deniesBeforeHostChainEvenWhenHostPrincipalIsAuthenticated() throws Exception {
        LogContextProperties properties = new LogContextProperties();
        properties.setIntegrationToken(TOKEN);
        IntegrationTokenFilter filter = new IntegrationTokenFilter(properties);
        AtomicInteger reachedHost = new AtomicInteger();
        for (String route : new String[]{"/log-context/v1/info", "/log-context/v1/events"}) {
            MockHttpServletRequest request = new MockHttpServletRequest("GET", route);
            request.setUserPrincipal(() -> "host-user");
            MockHttpServletResponse response = new MockHttpServletResponse();
            filter.doFilter(request, response, (req, res) -> reachedHost.incrementAndGet());
            assertThat(response.getStatus()).isEqualTo(401);
            assertThat(response.getHeader("Cache-Control")).isEqualTo("no-store");
            request.addHeader("Authorization", "Bearer " + TOKEN);
            filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> reachedHost.incrementAndGet());
        }
        assertThat(reachedHost).hasValue(2);
    }

    @Test
    void affectsOnlyExactRoutesAndRejectsDuplicateAuthorization() throws Exception {
        LogContextProperties properties = new LogContextProperties();
        properties.setIntegrationToken(TOKEN);
        IntegrationTokenFilter filter = new IntegrationTokenFilter(properties);
        AtomicInteger reachedHost = new AtomicInteger();
        filter.doFilter(new MockHttpServletRequest("GET", "/host-route"), new MockHttpServletResponse(),
                (req, res) -> reachedHost.incrementAndGet());
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/log-context/v1/info");
        request.addHeader("Authorization", "Bearer " + TOKEN);
        request.addHeader("Authorization", "Bearer " + TOKEN);
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, (req, res) -> reachedHost.incrementAndGet());
        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(reachedHost).hasValue(1);
        FilterRegistrationBean<IntegrationTokenFilter> registration =
                new LogContextAutoConfiguration().logContextTokenFilter(properties);
        assertThat(registration.getOrder()).isEqualTo(Ordered.HIGHEST_PRECEDENCE);
        assertThat(registration.getUrlPatterns()).containsExactly("/log-context/v1/info", "/log-context/v1/events");
    }
}
