package dev.logcontext.monitor.application.ingestion;

import dev.logcontext.monitor.core.incident.StructuralFingerprintV1;
import dev.logcontext.monitor.core.port.FingerprintStrategy;
import dev.logcontext.monitor.core.port.LogEventParser;
import dev.logcontext.monitor.core.port.LogSourceReader;
import dev.logcontext.monitor.core.context.ContextFormatter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import jakarta.annotation.PostConstruct;

@Configuration
@EnableScheduling
@EnableConfigurationProperties(IngestionProperties.class)
public class IngestionConfiguration {
    private final IngestionProperties properties;
    public IngestionConfiguration(IngestionProperties properties) { this.properties = properties; }
    @PostConstruct void validateBounds() { properties.validate(); }
    @Bean FingerprintStrategy fingerprintStrategy() { return new StructuralFingerprintV1(); }
    @Bean LogEventParser logEventParser(IngestionProperties p) { return new dev.logcontext.monitor.adapter.parser.java.JavaLogEventParser(p.getMaxEventLines(), p.getMaxEventBytes()); }
    @Bean ContextFormatter contextFormatter() { return new ContextFormatter(); }
}
