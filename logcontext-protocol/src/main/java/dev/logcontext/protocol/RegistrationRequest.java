package dev.logcontext.protocol;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** No credential is part of the registration payload; auth is carried in HTTP headers. */
public record RegistrationRequest(int schemaVersion, String applicationKey, UUID instanceId,
                                  String name, String basePackage, Instant bootTime,
                                  String advertisedBaseUrl, String protocolVersion,
                                  List<String> capabilities) {
    public RegistrationRequest {
        Objects.requireNonNull(applicationKey, "applicationKey");
        Objects.requireNonNull(instanceId, "instanceId");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(bootTime, "bootTime");
        Objects.requireNonNull(advertisedBaseUrl, "advertisedBaseUrl");
        Objects.requireNonNull(protocolVersion, "protocolVersion");
        capabilities = List.copyOf(Objects.requireNonNull(capabilities, "capabilities"));
        if (schemaVersion != ProtocolV1.SCHEMA_VERSION || applicationKey.length() > 80
                || name.length() > 80 || (basePackage != null && basePackage.length() > 255)
                || advertisedBaseUrl.length() > 512 || capabilities.size() > 32
                || protocolVersion.length() > 32 || !protocolVersion.equals("1")
                || capabilities.stream().anyMatch(value -> !java.util.Set.of("events", "conservative-sanitization", "detailed-sanitization", "heartbeat").contains(value))) {
            throw new IllegalArgumentException("Registration outside protocol limits");
        }
    }
}
