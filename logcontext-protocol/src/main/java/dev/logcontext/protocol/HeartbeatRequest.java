package dev.logcontext.protocol;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record HeartbeatRequest(int schemaVersion, String applicationKey, UUID instanceId,
                               Instant bootTime, String advertisedBaseUrl,
                               String protocolVersion) {
    public HeartbeatRequest {
        Objects.requireNonNull(applicationKey, "applicationKey");
        Objects.requireNonNull(instanceId, "instanceId");
        Objects.requireNonNull(bootTime, "bootTime");
        Objects.requireNonNull(advertisedBaseUrl, "advertisedBaseUrl");
        Objects.requireNonNull(protocolVersion, "protocolVersion");
        if (schemaVersion != ProtocolV1.SCHEMA_VERSION || applicationKey.length() > 80
                || advertisedBaseUrl.length() > 512 || !protocolVersion.equals("1")) throw new IllegalArgumentException("Heartbeat outside protocol limits");
    }
}
