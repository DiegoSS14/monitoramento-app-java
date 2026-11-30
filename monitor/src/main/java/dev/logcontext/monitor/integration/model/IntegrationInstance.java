package dev.logcontext.monitor.integration.model;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record IntegrationInstance(UUID applicationId, UUID instanceId, Instant bootTime,
                                 String advertisedBaseUrl, String protocolVersion,
                                 List<String> capabilities, Instant lastReceivedAt,
                                 boolean connected, String connectionState) {
    public IntegrationInstance {
        capabilities = List.copyOf(capabilities);
    }
    public int port() { return java.net.URI.create(advertisedBaseUrl).getPort(); }
}
