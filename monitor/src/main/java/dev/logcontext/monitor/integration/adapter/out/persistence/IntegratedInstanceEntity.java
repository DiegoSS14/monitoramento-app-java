package dev.logcontext.monitor.integration.adapter.out.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "integrated_instance")
@IdClass(IntegratedInstanceEntity.Key.class)
public class IntegratedInstanceEntity {
    @Id @Column(name = "application_id") private UUID applicationId;
    @Id @Column(name = "instance_id") private UUID instanceId;
    @ManyToOne @JoinColumn(name = "application_id", insertable = false, updatable = false)
    private IntegratedApplicationEntity application;
    @Column(name = "boot_time", nullable = false) private Instant bootTime;
    @Column(name = "advertised_base_url", nullable = false, length = 512) private String advertisedBaseUrl;
    @Column(name = "protocol_version", nullable = false, length = 32) private String protocolVersion;
    @Column(nullable = false, length = 2048) private String capabilities;
    @Column(name = "last_received_at", nullable = false) private Instant lastReceivedAt;
    protected IntegratedInstanceEntity() { }
    public UUID getApplicationId() { return applicationId; }
    public UUID getInstanceId() { return instanceId; }
    public Instant getBootTime() { return bootTime; }
    public String getAdvertisedBaseUrl() { return advertisedBaseUrl; }
    public String getProtocolVersion() { return protocolVersion; }
    public String getCapabilities() { return capabilities; }
    public Instant getLastReceivedAt() { return lastReceivedAt; }
    public void update(IntegratedApplicationEntity app, UUID instanceId, Instant bootTime,
                       String url, String protocol, String capabilities, Instant receivedAt) {
        this.applicationId = app.getId(); this.application = app; this.instanceId = instanceId;
        this.bootTime = bootTime; this.advertisedBaseUrl = url; this.protocolVersion = protocol;
        this.capabilities = capabilities; this.lastReceivedAt = receivedAt;
    }
    public static final class Key implements Serializable {
        public UUID applicationId; public UUID instanceId;
        public Key() { }
        @Override public boolean equals(Object other) {
            return other instanceof Key key && java.util.Objects.equals(applicationId, key.applicationId)
                    && java.util.Objects.equals(instanceId, key.instanceId);
        }
        @Override public int hashCode() { return java.util.Objects.hash(applicationId, instanceId); }
    }
}
