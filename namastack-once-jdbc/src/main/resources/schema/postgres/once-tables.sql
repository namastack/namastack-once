-- Default Namastack Once marker table. Existing tables are not migrated.
CREATE TABLE IF NOT EXISTS once_marker (
    idempotency_hash CHAR(64) NOT NULL PRIMARY KEY,
    scope VARCHAR(200) NOT NULL,
    request_fingerprint VARCHAR(255) NULL,
    created_at TIMESTAMP(6) NOT NULL,
    expires_at TIMESTAMP(6) NULL
);
CREATE INDEX IF NOT EXISTS ix_once_marker_expires_at ON once_marker (expires_at, idempotency_hash);
