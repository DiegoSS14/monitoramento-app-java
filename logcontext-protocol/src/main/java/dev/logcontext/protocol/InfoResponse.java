package dev.logcontext.protocol;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public record InfoResponse(int schemaVersion, UUID applicationId, UUID instanceId, String name,
                          String basePackage, Instant bootTime, String protocolVersion,
                          List<String> capabilities, boolean configurationRequired) {
    public InfoResponse {
        Objects.requireNonNull(applicationId, "applicationId");
        Objects.requireNonNull(instanceId, "instanceId");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(protocolVersion, "protocolVersion");
        capabilities = List.copyOf(Objects.requireNonNull(capabilities, "capabilities"));
        if (schemaVersion != ProtocolV1.SCHEMA_VERSION || name.length() > 80
                || (basePackage != null && basePackage.length() > 255) || capabilities.size() > 32) {
            throw new IllegalArgumentException("Info outside protocol limits");
        }
    }
}
