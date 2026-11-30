package dev.logcontext.monitor.core.model;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public record MonitoredApplication(
        UUID id,
        String name,
        String basePackage,
        String parserId,
        boolean enabled,
        Instant createdAt,
        Instant updatedAt,
        long version,
        long configurationRevision,
        List<LogSource> sources) {

    public static final String JAVA_SPRING_PARSER_ID = "java-spring";
    public static final int MAX_NAME_LENGTH = 80;
    public static final int MAX_APPLICATIONS = 20;
    public static final int MAX_ENABLED_APPLICATIONS = 10;
    public static final int MAX_SOURCES = 10;

    public MonitoredApplication {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(basePackage, "basePackage");
        Objects.requireNonNull(parserId, "parserId");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(updatedAt, "updatedAt");
        sources = List.copyOf(Objects.requireNonNull(sources, "sources"));
        if (version < 0 || configurationRevision < 1) {
            throw new IllegalArgumentException("Versão ou revisão de configuração inválida.");
        }
    }
}
