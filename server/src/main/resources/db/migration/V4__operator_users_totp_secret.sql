-- CanBağı V4 — operator_users tablosuna TOTP gizli anahtar sütunu ekle
ALTER TABLE operator_users
    ADD COLUMN IF NOT EXISTS totp_secret TEXT NOT NULL DEFAULT '';
