package dev.logcontext.starter;

import dev.logcontext.protocol.InfoResponse;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.nio.charset.StandardCharsets;

final class LogContextState {
    static final String PROTOCOL_VERSION = "1";
    static final List<String> CAPABILITIES = List.of("events", "detailed-sanitization", "heartbeat");
    private final UUID instanceId = UUID.randomUUID();
    private final Instant bootTime = Instant.now();
    private final String name;
    private final String basePackage;
    private volatile boolean configurationRequired;
    private final UUID applicationId;
    private final AtomicLong failures = new AtomicLong();

    LogContextState(String name, String basePackage, boolean configurationRequired) {
        this(name, basePackage, configurationRequired, name);
    }

    LogContextState(String name, String basePackage, boolean configurationRequired, String applicationKey) {
        this.name = name;
        this.basePackage = basePackage;
        this.configurationRequired = configurationRequired;
        this.applicationId = UUID.nameUUIDFromBytes(
                ("logcontext:application:" + (applicationKey == null ? "unconfigured" : applicationKey))
                        .getBytes(StandardCharsets.UTF_8));
    }

    UUID instanceId() { return instanceId; }
    Instant bootTime() { return bootTime; }
    UUID applicationId() { return applicationId; }
    boolean configurationRequired() { return configurationRequired; }
    void configurationFailure() { configurationRequired = true; failures.incrementAndGet(); }
    void captureFailure() { failures.incrementAndGet(); }
    long failureCount() { return failures.get(); }

    InfoResponse info() {
        return new InfoResponse(1, applicationId(), instanceId, name, basePackage, bootTime,
                PROTOCOL_VERSION, CAPABILITIES, configurationRequired);
    }
}
