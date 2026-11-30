package dev.logcontext.monitor.integration.config;
import dev.logcontext.monitor.integration.application.IntegrationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import java.time.Clock;
@Configuration
@EnableConfigurationProperties(IntegrationProperties.class)
public class IntegrationConfiguration {
    @Bean Clock integrationClock() { return Clock.systemUTC(); }
}
