-- V003__document_staging.sql
-- Staging table for raw document bytes.
--
-- Raw bytes are written here by FetchDocumentActivity (IngestionGatewayService)
-- and read + deleted by ParseDocumentActivity (ParsingWorker).
-- This avoids flowing large binary payloads through Temporal (2 MB default limit).
--
-- Backend selection: this table is only used when workflow-config.yaml sets
--   staging_store.backend = db   (the default)
-- The object-store backend writes to an S3-compatible bucket instead.

CREATE TABLE IF NOT EXISTS document_staging (
    staging_key  VARCHAR(255) NOT NULL,
    content      BYTEA        NOT NULL,
    mime_type    VARCHAR(255),
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    expires_at   TIMESTAMPTZ,          -- optional TTL; NULL = no expiry

    CONSTRAINT pk_document_staging PRIMARY KEY (staging_key)
);

-- Index to support periodic TTL-based cleanup jobs (soft-expiry GC).
CREATE INDEX IF NOT EXISTS idx_document_staging_expires_at ON document_staging (expires_at)
    WHERE expires_at IS NOT NULL;

COMMENT ON TABLE document_staging IS
    'Transient storage for raw document bytes during IngestionWorkflow execution. '
    'Entries are deleted by ParseDocumentActivity after successful parsing.';
