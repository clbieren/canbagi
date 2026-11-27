-- CanBağı Faz 3.1 (A4 + A5) — audit_log DB düzeyinde ekleme-sadece tetikleyicisi ve unresolved_sightings tablosu

CREATE OR REPLACE FUNCTION prevent_audit_log_mutation()
RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION 'audit_log is append-only; UPDATE and DELETE are forbidden';
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_audit_log_no_update ON audit_log;
CREATE TRIGGER trg_audit_log_no_update
    BEFORE UPDATE ON audit_log
    FOR EACH ROW EXECUTE FUNCTION prevent_audit_log_mutation();

DROP TRIGGER IF EXISTS trg_audit_log_no_delete ON audit_log;
CREATE TRIGGER trg_audit_log_no_delete
    BEFORE DELETE ON audit_log
    FOR EACH ROW EXECUTE FUNCTION prevent_audit_log_mutation();

CREATE TABLE IF NOT EXISTS unresolved_sightings (
    id VARCHAR(128) PRIMARY KEY,
    dedup_key VARCHAR(256) NOT NULL UNIQUE,
    observer_device_id_hex VARCHAR(16) NOT NULL,
    target_kisa_id_hex VARCHAR(16) NOT NULL,
    target_seq INT NOT NULL,
    rssi_avg_dbm INT NOT NULL,
    rssi_max_dbm INT NOT NULL,
    sample_count INT NOT NULL,
    observer_geom GEOGRAPHY(Point, 4326),
    claimed_lat DOUBLE PRECISION,
    claimed_lon DOUBLE PRECISION,
    observation_age_min INT NOT NULL,
    received_at_epoch_sec BIGINT NOT NULL,
    reconstructed_epoch_sec BIGINT NOT NULL,
    resolved_to_message_id VARCHAR(128),
    raw_bytes BYTEA NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_unresolved_kisa_seq
    ON unresolved_sightings (target_kisa_id_hex, target_seq);

CREATE INDEX IF NOT EXISTS idx_unresolved_kisa_unresolved
    ON unresolved_sightings (target_kisa_id_hex)
    WHERE resolved_to_message_id IS NULL;
