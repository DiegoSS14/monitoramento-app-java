package dev.logcontext.starter;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.boot.test.context.FilteredClassLoader;
import static org.assertj.core.api.Assertions.assertThat;

class LogContextAutoConfigurationTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(LogContextAutoConfiguration.class));

    @Test
    void disabledByDefaultCreatesNoStarterBeans() {
        runner.run(context -> {
            assertThat(context).doesNotHaveBean(LogContextState.class);
            assertThat(context).doesNotHaveBean(EventBuffer.class);
            assertThat(context).doesNotHaveBean(LogContextController.class);
        });
    }

    @Test
    void missingSlf4jApiOrMvcSafelyDisablesAutoconfiguration() {
        for (String missing : new String[]{"org.slf4j", "org.springframework.web.servlet"}) {
            new WebApplicationContextRunner().withClassLoader(new FilteredClassLoader(missing))
                    .withConfiguration(AutoConfigurations.of(LogContextAutoConfiguration.class))
                    .withPropertyValues("logcontext.enabled=true")
                    .run(context -> {
                        assertThat(context).hasNotFailed();
                        assertThat(context).doesNotHaveBean(LogContextState.class);
                    });
        }
    }

    @Test
    void invalidBoundsAndIdentityDoNotBreakHostStartup() {
        new WebApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(LogContextAutoConfiguration.class))
                .withPropertyValues("logcontext.enabled=true", "logcontext.event-buffer-size=not-a-number",
                        "logcontext.event-buffer-bytes=-1", "logcontext.application-id=invalid identity")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBean(LogContextState.class).configurationRequired()).isTrue();
                    assertThat(context.getBean(LogContextState.class).failureCount()).isPositive();
                });
    }

    @Test
    void identityIsStableBeforeRegistrationButInstanceIsFresh() {
        LogContextState first = new LogContextState("first", "dev.example", false, "orders-api");
        LogContextState second = new LogContextState("renamed", "dev.example", false, "orders-api");
        assertThat(first.applicationId()).isEqualTo(second.applicationId());
        assertThat(first.instanceId()).isNotEqualTo(second.instanceId());
    }

    @Test
    void enabledWithoutServletWebApplicationDoesNotCreateStarterBeans() {
        runner.withPropertyValues("logcontext.enabled=true").run(context -> {
            assertThat(context).doesNotHaveBean(LogContextState.class);
            assertThat(context).doesNotHaveBean(EventBuffer.class);
        });
    }
}
