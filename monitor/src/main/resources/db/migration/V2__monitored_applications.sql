CREATE TABLE monitored_application (
    id UUID PRIMARY KEY,
    name VARCHAR(80) NOT NULL,
    base_package VARCHAR(255) NOT NULL,
    parser_id VARCHAR(64) NOT NULL,
    enabled BOOLEAN NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    version BIGINT NOT NULL,
    configuration_revision BIGINT NOT NULL,
    CONSTRAINT ck_monitored_application_version CHECK (version >= 0),
    CONSTRAINT ck_monitored_application_config_revision CHECK (configuration_revision >= 1)
);

CREATE TABLE log_source (
    id UUID PRIMARY KEY,
    application_id UUID NOT NULL,
    source_type VARCHAR(16) NOT NULL,
    root_id VARCHAR(64) NOT NULL,
    relative_path VARCHAR(2048) NOT NULL,
    initial_position VARCHAR(16) NOT NULL,
    state VARCHAR(24) NOT NULL,
    configured BOOLEAN NOT NULL DEFAULT TRUE,
    revision BIGINT NOT NULL,
    CONSTRAINT fk_log_source_application FOREIGN KEY (application_id)
        REFERENCES monitored_application (id) ON DELETE CASCADE,
    CONSTRAINT uk_log_source_identity UNIQUE (application_id, source_type, root_id, relative_path),
    CONSTRAINT ck_log_source_type CHECK (source_type IN ('FILE', 'DIRECTORY')),
    CONSTRAINT ck_log_source_position CHECK (initial_position IN ('END', 'BEGINNING')),
    CONSTRAINT ck_log_source_state CHECK (state IN ('READY', 'WAITING_FILE', 'UNREADABLE')),
    CONSTRAINT ck_log_source_revision CHECK (revision >= 1)
);

CREATE INDEX ix_monitored_application_enabled ON monitored_application (enabled);
CREATE INDEX ix_log_source_application ON log_source (application_id);
