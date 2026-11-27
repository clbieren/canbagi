-- CanBağı Faz 3 — V2 Yükseltme Göçü (2FA yer tutucu sütunu, hız sınırı olay tablosu ve ek indeksler)
ALTER TABLE operator_users
    ADD COLUMN IF NOT EXISTS totp_enabled BOOLEAN NOT NULL DEFAULT FALSE;

CREATE TABLE IF NOT EXISTS rate_limit_events (
    id BIGSERIAL PRIMARY KEY,
    bucket_key VARCHAR(128) NOT NULL,
    event_epoch_sec BIGINT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_rate_limit_bucket_time
    ON rate_limit_events (bucket_key, event_epoch_sec);

CREATE INDEX IF NOT EXISTS idx_audit_log_created_at
    ON audit_log (created_at_epoch_sec);
