CREATE TABLE integrated_application (
    id UUID PRIMARY KEY,
    application_key VARCHAR(80) NOT NULL,
    name VARCHAR(80) NOT NULL,
    base_package VARCHAR(255),
    parser_id VARCHAR(64) NOT NULL DEFAULT 'java-spring',
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    version BIGINT NOT NULL,
    CONSTRAINT uk_integrated_application_key UNIQUE (application_key),
    CONSTRAINT ck_integrated_application_version CHECK (version >= 0)
);

CREATE TABLE integrated_instance (
    application_id UUID NOT NULL,
    instance_id UUID NOT NULL,
    boot_time TIMESTAMP WITH TIME ZONE NOT NULL,
    advertised_base_url VARCHAR(512) NOT NULL,
    protocol_version VARCHAR(32) NOT NULL,
    capabilities VARCHAR(2048) NOT NULL,
    last_received_at TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (application_id, instance_id),
    CONSTRAINT fk_integrated_instance_application FOREIGN KEY (application_id)
        REFERENCES integrated_application(id)
);

CREATE INDEX ix_integrated_instance_lease ON integrated_instance(last_received_at);
