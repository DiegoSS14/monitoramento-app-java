package dev.logcontext.monitor.adapter.out.persistence;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "monitored_application")
public class MonitoredApplicationEntity {
    @Id
    private UUID id;
    @Column(nullable = false, length = 80)
    private String name;
    @Column(name = "base_package", nullable = false, length = 255)
    private String basePackage;
    @Column(name = "parser_id", nullable = false, length = 64)
    private String parserId;
    @Column(nullable = false)
    private boolean enabled;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
    @Version
    @Column(nullable = false)
    private long version;
    @Column(name = "configuration_revision", nullable = false)
    private long configurationRevision;
    @OneToMany(mappedBy = "application", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @OrderBy("id ASC")
    private List<LogSourceEntity> sources = new ArrayList<>();

    protected MonitoredApplicationEntity() { }

    void initialize(UUID id, String name, String basePackage, String parserId, boolean enabled,
                    Instant createdAt, Instant updatedAt, long configurationRevision) {
        this.id = id;
        this.name = name;
        this.basePackage = basePackage;
        this.parserId = parserId;
        this.enabled = enabled;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
        this.configurationRevision = configurationRevision;
    }

    void update(String name, String basePackage, String parserId, boolean enabled, Instant updatedAt,
                long configurationRevision) {
        this.name = name;
        this.basePackage = basePackage;
        this.parserId = parserId;
        this.enabled = enabled;
        this.updatedAt = updatedAt;
        this.configurationRevision = configurationRevision;
    }

    List<LogSourceEntity> mutableSources() { return sources; }
    UUID getId() { return id; }
    String getName() { return name; }
    String getBasePackage() { return basePackage; }
    String getParserId() { return parserId; }
    boolean isEnabled() { return enabled; }
    Instant getCreatedAt() { return createdAt; }
    Instant getUpdatedAt() { return updatedAt; }
    long getVersion() { return version; }
    long getConfigurationRevision() { return configurationRevision; }
    List<LogSourceEntity> getSources() { return sources; }
}
