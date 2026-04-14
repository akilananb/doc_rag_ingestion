-- V004: Admin upload storage
--
-- Stores raw file bytes uploaded via the Admin Upload Panel when the
-- DatabaseUploadStore backend is active (the default).
--
-- When ObjectStoreUploadStore is used instead, this table is not written to —
-- bytes are stored in the configured S3-compatible bucket. Switch backends via
-- the `upload_store.backend` key in workflow-config.yaml.

CREATE TABLE IF NOT EXISTS admin_uploads (
    upload_id    UUID         NOT NULL,
    filename     VARCHAR(500) NOT NULL,
    mime_type    VARCHAR(255),
    content      BYTEA        NOT NULL,
    storage_ref  VARCHAR(500) NOT NULL,   -- opaque ref passed as TriggerEvent.sourceRef
    uploaded_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    CONSTRAINT pk_admin_uploads PRIMARY KEY (upload_id)
);

-- Index for fast lookup by storage_ref (used by connectors to resolve file bytes).
CREATE INDEX IF NOT EXISTS idx_admin_uploads_storage_ref ON admin_uploads (storage_ref);
