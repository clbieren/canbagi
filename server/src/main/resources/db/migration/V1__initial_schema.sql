-- CanBağı Faz 3 — Başlangıç Şeması (PostgreSQL + PostGIS)
CREATE EXTENSION IF NOT EXISTS postgis;

CREATE TABLE devices (
    device_id_hex VARCHAR(16) PRIMARY KEY,
    alt_device_id_hex VARCHAR(16),
    public_key_x509 BYTEA NOT NULL,
    public_key_compressed_33 BYTEA NOT NULL,
    platform VARCHAR(32) NOT NULL,
    app_version VARCHAR(32) NOT NULL,
    registered_at_epoch_sec BIGINT NOT NULL
);

CREATE INDEX idx_devices_alt_id ON devices (alt_device_id_hex);

CREATE TABLE device_keys (
    device_id_hex VARCHAR(16) PRIMARY KEY REFERENCES devices(device_id_hex) ON DELETE CASCADE,
    wrapped_k_cihaz BYTEA NOT NULL,
    key_version VARCHAR(64) NOT NULL,
    updated_at_epoch_sec BIGINT NOT NULL
);

CREATE TABLE sos_messages (
    id VARCHAR(128) PRIMARY KEY,
    dedup_key VARCHAR(128) NOT NULL UNIQUE,
    kind VARCHAR(16) NOT NULL,
    device_id_hex VARCHAR(32) NOT NULL,
    message_id_hex VARCHAR(64) NOT NULL,
    kisa_id_hex VARCHAR(16) NOT NULL,
    seq INT NOT NULL,
    age_minutes INT NOT NULL,
    created_epoch_hint_sec BIGINT,
    received_at_epoch_sec BIGINT NOT NULL,
    reconstructed_epoch_sec BIGINT NOT NULL,
    geom GEOGRAPHY(Point, 4326),
    is_coarse_location BOOLEAN NOT NULL DEFAULT FALSE,
    people_count INT,
    battery_percent INT,
    accuracy_meters INT,
    is_tombstone BOOLEAN NOT NULL DEFAULT FALSE,
    is_unregistered BOOLEAN NOT NULL DEFAULT FALSE,
    is_mock_location BOOLEAN NOT NULL DEFAULT FALSE,
    is_auto_triggered BOOLEAN NOT NULL DEFAULT FALSE,
    has_inconsistent_sighting BOOLEAN NOT NULL DEFAULT FALSE,
    signature_valid BOOLEAN NOT NULL DEFAULT FALSE,
    trust_score INT NOT NULL,
    trust_level VARCHAR(32) NOT NULL,
    trust_reasons TEXT NOT NULL DEFAULT '',
    raw_bytes BYTEA NOT NULL
);

CREATE INDEX idx_sos_messages_geom ON sos_messages USING GIST (geom);
CREATE INDEX idx_sos_messages_msg_id ON sos_messages (message_id_hex);
CREATE INDEX idx_sos_messages_kisa_id ON sos_messages (kisa_id_hex);

CREATE TABLE sightings (
    id VARCHAR(128) PRIMARY KEY,
    dedup_key VARCHAR(256) NOT NULL UNIQUE,
    observer_device_id_hex VARCHAR(16) NOT NULL,
    target_message_id_hex VARCHAR(64),
    target_kisa_id_hex VARCHAR(16),
    target_seq INT,
    rssi_avg_dbm INT NOT NULL,
    rssi_max_dbm INT NOT NULL,
    sample_count INT NOT NULL,
    observer_geom GEOGRAPHY(Point, 4326),
    observation_age_min INT NOT NULL,
    received_at_epoch_sec BIGINT NOT NULL,
    reconstructed_epoch_sec BIGINT NOT NULL,
    inconsistent_with_target BOOLEAN NOT NULL DEFAULT FALSE,
    raw_bytes BYTEA NOT NULL
);

CREATE INDEX idx_sightings_target_msg ON sightings (target_message_id_hex);
CREATE INDEX idx_sightings_target_kisa ON sightings (target_kisa_id_hex);

CREATE TABLE incidents (
    incident_id VARCHAR(64) PRIMARY KEY,
    status VARCHAR(32) NOT NULL DEFAULT 'aranıyor',
    updated_at_epoch_sec BIGINT NOT NULL
);

CREATE TABLE incident_members (
    incident_id VARCHAR(64) NOT NULL REFERENCES incidents(incident_id) ON DELETE CASCADE,
    device_id_hex VARCHAR(32) NOT NULL,
    latest_message_id VARCHAR(128) NOT NULL REFERENCES sos_messages(id) ON DELETE CASCADE,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    PRIMARY KEY (incident_id, device_id_hex)
);

CREATE TABLE acks (
    ack_id VARCHAR(128) PRIMARY KEY,
    target_id VARCHAR(128) NOT NULL,
    issued_at_epoch_sec BIGINT NOT NULL,
    signature_b64 TEXT NOT NULL
);

CREATE INDEX idx_acks_issued_at ON acks (issued_at_epoch_sec);

CREATE TABLE audit_log (
    id VARCHAR(64) PRIMARY KEY,
    actor_id VARCHAR(128) NOT NULL,
    actor_role VARCHAR(32) NOT NULL,
    action VARCHAR(64) NOT NULL,
    target_id VARCHAR(128) NOT NULL,
    details TEXT NOT NULL,
    ip_address VARCHAR(64) NOT NULL,
    created_at_epoch_sec BIGINT NOT NULL
);

CREATE TABLE operator_users (
    user_id VARCHAR(64) PRIMARY KEY,
    username VARCHAR(64) NOT NULL UNIQUE,
    role VARCHAR(32) NOT NULL,
    password_hash TEXT NOT NULL,
    created_at_epoch_sec BIGINT NOT NULL
);
