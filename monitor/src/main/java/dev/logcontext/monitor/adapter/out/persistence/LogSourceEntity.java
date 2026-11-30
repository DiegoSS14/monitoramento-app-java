package dev.logcontext.monitor.adapter.out.persistence;

import dev.logcontext.monitor.core.model.InitialPosition;
import dev.logcontext.monitor.core.model.SourceState;
import dev.logcontext.monitor.core.model.SourceType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.util.UUID;

@Entity
@Table(name = "log_source", uniqueConstraints = @UniqueConstraint(name = "uk_log_source_identity",
        columnNames = {"application_id", "source_type", "root_id", "relative_path"}))
public class LogSourceEntity {
    @Id
    private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "application_id", nullable = false)
    private MonitoredApplicationEntity application;
    @Enumerated(EnumType.STRING)
    @Column(name = "source_type", nullable = false, length = 16)
    private SourceType type;
    @Column(name = "root_id", nullable = false, length = 64)
    private String rootId;
    @Column(name = "relative_path", nullable = false, length = 2048)
    private String relativePath;
    @Enumerated(EnumType.STRING)
    @Column(name = "initial_position", nullable = false, length = 16)
    private InitialPosition initialPosition;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private SourceState state;
    @Column(nullable = false)
    private long revision;
    @Column(nullable = false)
    private boolean configured;

    protected LogSourceEntity() { }

    void initialize(UUID id, MonitoredApplicationEntity application, SourceType type, String rootId,
                    String relativePath, InitialPosition initialPosition, SourceState state, boolean configured,
                    long revision) {
        this.id = id;
        this.application = application;
        this.type = type;
        this.rootId = rootId;
        this.relativePath = relativePath;
        this.initialPosition = initialPosition;
        this.state = state;
        this.configured = configured;
        this.revision = revision;
    }

    void update(InitialPosition initialPosition, SourceState state, boolean configured, long revision) {
        this.initialPosition = initialPosition;
        this.state = state;
        this.configured = configured;
        this.revision = revision;
    }

    UUID getId() { return id; }
    SourceType getType() { return type; }
    String getRootId() { return rootId; }
    String getRelativePath() { return relativePath; }
    InitialPosition getInitialPosition() { return initialPosition; }
    SourceState getState() { return state; }
    long getRevision() { return revision; }
    boolean isConfigured() { return configured; }
}
