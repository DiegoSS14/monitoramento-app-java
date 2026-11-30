CREATE TABLE incident (
    id UUID PRIMARY KEY,
    application_id UUID NOT NULL,
    application_origin VARCHAR(16) NOT NULL,
    monitored_application_id UUID,
    integrated_application_id UUID,
    fingerprint_version INTEGER NOT NULL,
    fingerprint VARCHAR(64) NOT NULL,
    root_exception_class VARCHAR(512),
    application_frame_class VARCHAR(512),
    application_frame_method VARCHAR(256),
    severity VARCHAR(16) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'OPEN',
    occurrence_count BIGINT NOT NULL DEFAULT 1,
    first_seen TIMESTAMP WITH TIME ZONE NOT NULL,
    last_seen TIMESTAMP WITH TIME ZONE NOT NULL,
    first_sample CLOB NOT NULL,
    last_sample CLOB NOT NULL,
    CONSTRAINT fk_incident_file_application FOREIGN KEY (monitored_application_id) REFERENCES monitored_application(id),
    CONSTRAINT fk_incident_starter_application FOREIGN KEY (integrated_application_id) REFERENCES integrated_application(id),
    CONSTRAINT ck_incident_application_origin CHECK ((application_origin='FILES' AND monitored_application_id IS NOT NULL AND integrated_application_id IS NULL) OR (application_origin='STARTER' AND integrated_application_id IS NOT NULL AND monitored_application_id IS NULL)),
    CONSTRAINT uk_incident_fingerprint UNIQUE (application_origin, application_id, fingerprint_version, fingerprint),
    CONSTRAINT ck_incident_fingerprint_version CHECK (fingerprint_version > 0),
    CONSTRAINT ck_incident_count CHECK (occurrence_count > 0),
    CONSTRAINT ck_incident_status CHECK (status IN ('OPEN','IN_PROGRESS','RESOLVED')),
    CONSTRAINT ck_incident_severity CHECK (severity IN ('TRACE','DEBUG','INFO','WARN','ERROR','FATAL','UNKNOWN'))
);

CREATE TABLE incident_occurrence (
    id UUID PRIMARY KEY,
    incident_id UUID NOT NULL,
    replay_key VARCHAR(64) NOT NULL,
    origin VARCHAR(16) NOT NULL,
    source_id UUID,
    source_revision BIGINT,
    file_identity VARCHAR(256),
    generation BIGINT,
    start_offset BIGINT,
    end_offset BIGINT,
    starter_application_id UUID,
    instance_id UUID,
    sequence BIGINT,
    occurred_at TIMESTAMP WITH TIME ZONE NOT NULL,
    ingested_at TIMESTAMP WITH TIME ZONE NOT NULL,
    sanitized_sample CLOB NOT NULL,
    CONSTRAINT fk_occurrence_incident FOREIGN KEY (incident_id) REFERENCES incident(id) ON DELETE CASCADE,
    CONSTRAINT ck_occurrence_origin CHECK (origin IN ('FILES','STARTER')),
    CONSTRAINT ck_occurrence_identity CHECK (
        (origin='FILES' AND source_id IS NOT NULL AND source_revision > 0 AND file_identity IS NOT NULL
            AND generation >= 0 AND start_offset >= 0 AND end_offset > start_offset
            AND starter_application_id IS NULL AND instance_id IS NULL AND sequence IS NULL)
        OR
        (origin='STARTER' AND source_id IS NULL AND source_revision IS NULL AND file_identity IS NULL
            AND generation IS NULL AND start_offset IS NULL AND end_offset IS NULL
            AND starter_application_id IS NOT NULL AND instance_id IS NOT NULL AND sequence > 0)
    )
);
ALTER TABLE incident_occurrence ADD CONSTRAINT fk_occurrence_file_source FOREIGN KEY (source_id) REFERENCES log_source(id);
ALTER TABLE incident_occurrence ADD CONSTRAINT fk_occurrence_starter_application FOREIGN KEY (starter_application_id) REFERENCES integrated_application(id);
CREATE UNIQUE INDEX uk_occurrence_replay_key ON incident_occurrence(replay_key);
CREATE UNIQUE INDEX uk_occurrence_starter_identity ON incident_occurrence(starter_application_id, instance_id, sequence);
CREATE INDEX ix_occurrence_incident_recent ON incident_occurrence(incident_id, ingested_at DESC);

CREATE TABLE source_checkpoint (
    source_id UUID NOT NULL,
    source_revision BIGINT NOT NULL,
    file_identity VARCHAR(256) NOT NULL,
    generation BIGINT NOT NULL,
    byte_offset BIGINT NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (source_id, source_revision, file_identity, generation),
    CONSTRAINT fk_checkpoint_source FOREIGN KEY (source_id) REFERENCES log_source(id),
    CONSTRAINT ck_checkpoint_bounds CHECK (source_revision > 0 AND generation >= 0 AND byte_offset >= 0)
);

CREATE TABLE starter_checkpoint (
    application_id UUID NOT NULL,
    instance_id UUID NOT NULL,
    sequence BIGINT NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (application_id, instance_id),
    CONSTRAINT fk_starter_checkpoint_application FOREIGN KEY (application_id) REFERENCES integrated_application(id),
    CONSTRAINT ck_starter_checkpoint_sequence CHECK (sequence >= 0)
);

CREATE INDEX ix_incident_application_last_seen ON incident(application_id, last_seen DESC);
CREATE INDEX ix_incident_application_status_severity ON incident(application_id, status, severity);
CREATE INDEX ix_incident_retention ON incident(last_seen, id);
