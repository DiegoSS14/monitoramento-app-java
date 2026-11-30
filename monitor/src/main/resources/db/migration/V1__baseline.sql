CREATE TABLE monitor_installation (
    installation_key VARCHAR(32) PRIMARY KEY,
    marker VARCHAR(64) NOT NULL
);

INSERT INTO monitor_installation (installation_key, marker)
VALUES ('baseline', 'monitor-installation-v1');
