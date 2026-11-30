package dev.logcontext.monitor.integration.adapter.out.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "integrated_application")
public class IntegratedApplicationEntity {
    @Id private UUID id;
    @Column(name = "application_key", nullable = false, length = 80) private String applicationKey;
    @Column(nullable = false, length = 80) private String name;
    @Column(name = "base_package", length = 255) private String basePackage;
    @Column(name = "parser_id", nullable = false, length = 64) private String parserId;
    @Column(nullable = false) private boolean enabled;
    @Column(name = "created_at", nullable = false) private Instant createdAt;
    @Column(name = "updated_at", nullable = false) private Instant updatedAt;
    @Version @Column(nullable = false) private long version;
    protected IntegratedApplicationEntity() { }
    public UUID getId() { return id; }
    public String getApplicationKey() { return applicationKey; }
    public String getName() { return name; }
    public String getBasePackage() { return basePackage; }
    public String getParserId() { return parserId; }
    public boolean isEnabled() { return enabled; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public long getVersion() { return version; }
    public void initialize(String key, String name, String basePackage, Instant now) {
        this.id = UUID.nameUUIDFromBytes(("logcontext:application:" + key).getBytes(java.nio.charset.StandardCharsets.UTF_8)); this.applicationKey = key; this.name = name;
        this.basePackage = basePackage; this.parserId = "java-spring"; this.enabled = true;
        this.createdAt = now; this.updatedAt = now;
    }
    public void edit(String name, String basePackage, Instant now) {
        this.name = name; this.basePackage = basePackage; this.updatedAt = now;
    }
    public void enabled(boolean enabled, Instant now) { this.enabled = enabled; this.updatedAt = now; }
}
