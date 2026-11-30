package dev.logcontext.starter;

import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurationPackages;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.core.Ordered;
import jakarta.servlet.DispatcherType;

@AutoConfiguration
@ConditionalOnProperty(prefix = "logcontext", name = "enabled", havingValue = "true")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnClass(name = {"org.springframework.web.servlet.DispatcherServlet",
        "jakarta.servlet.Servlet", "org.slf4j.LoggerFactory"})
@EnableConfigurationProperties(LogContextProperties.class)
public class LogContextAutoConfiguration {
    @Bean
    LogContextState logContextState(LogContextProperties properties, Environment environment,
                                    ApplicationContext context,
                                    @Value("${spring.application.name:}") String springApplicationName) {
        String displayName = safeDisplayName(environment.getProperty("spring.application.name"));
        String appId = properties.getApplicationId();
        if (appId == null || appId.isBlank()) appId = springApplicationName;
        if (appId != null && !appId.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,79}")) appId = null;
        properties.setApplicationId(appId);
        String basePackage = properties.getBasePackage();
        boolean explicitPackage = basePackage != null && !basePackage.isBlank();
        if (basePackage != null && !validPackage(basePackage)) basePackage = null;
        if (!explicitPackage && AutoConfigurationPackages.has(context)) {
            List<String> candidates = AutoConfigurationPackages.get(context);
            if (candidates.size() == 1 && validPackage(candidates.get(0))) basePackage = candidates.get(0);
        }
        LogContextState state = new LogContextState(displayName, basePackage,
                appId == null || basePackage == null, appId);
        if (!IntegrationAuthentication.validToken(properties.getIntegrationToken())) state.configurationFailure();
        validateBound(environment, "logcontext.event-buffer-size", 1, 1000, state);
        validateBound(environment, "logcontext.event-buffer-bytes", 1024, 8L * 1024 * 1024, state);
        return state;
    }

    @Bean
    EventBuffer logContextEventBuffer(LogContextProperties properties, LogContextState state) {
        try {
            return new EventBuffer(state.instanceId(), properties.getEventBufferSize(), properties.getEventBufferBytes());
        } catch (IllegalArgumentException invalid) {
            state.configurationFailure();
            return new EventBuffer(state.instanceId(), 1, 1024);
        }
    }

    @Bean
    FilterRegistrationBean<IntegrationTokenFilter> logContextTokenFilter(LogContextProperties properties) {
        FilterRegistrationBean<IntegrationTokenFilter> registration =
                new FilterRegistrationBean<>(new IntegrationTokenFilter(properties));
        registration.setName("logcontext-integration-auth");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        registration.setDispatcherTypes(DispatcherType.REQUEST, DispatcherType.ASYNC);
        registration.addUrlPatterns("/log-context/v1/info", "/log-context/v1/events");
        return registration;
    }

    @Bean
    LogContextController logContextController(LogContextProperties properties, LogContextState state,
                                               EventBuffer buffer) {
        return new LogContextController(properties, state, buffer);
    }

    @Bean
    LogContextLifecycle logContextLifecycle(LogContextProperties properties, LogContextState state,
                                           EventBuffer buffer) {
        return new LogContextLifecycle(properties, state, buffer);
    }

    private static String safeDisplayName(String configured) {
        if (configured == null || configured.isBlank() || configured.length() > 80
                || configured.chars().anyMatch(Character::isISOControl)) return "application";
        return configured;
    }

    private static boolean validPackage(String value) {
        return value.length() <= 255 && !value.startsWith("org.springframework.")
                && !value.startsWith("dev.logcontext.") && !value.startsWith("java.")
                && value.matches("[\\p{javaJavaIdentifierStart}][\\p{javaJavaIdentifierPart}]*(?:\\.[\\p{javaJavaIdentifierStart}][\\p{javaJavaIdentifierPart}]*)+");
    }

    private static void validateBound(Environment environment, String key, long minimum, long maximum,
                                      LogContextState state) {
        String configured = environment.getProperty(key);
        if (configured == null) return;
        try {
            long value = Long.parseLong(configured);
            if (value < minimum || value > maximum) state.configurationFailure();
        } catch (NumberFormatException invalid) {
            state.configurationFailure();
        }
    }
}
