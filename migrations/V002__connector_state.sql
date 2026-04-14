-- V002__connector_state.sql
-- Tracks poll cursor / watermark per connector config.
-- Used by IngestionGatewayService (Poll trigger path) to resume from the last
-- successfully processed document rather than re-ingesting the full source on
-- every scheduled run.
--
-- Schema
-- ------
-- id                 BIGSERIAL PRIMARY KEY
--   Internal surrogate key.
--
-- connector_config_id  VARCHAR(128) NOT NULL UNIQUE
--   Matches the `id` field in workflow-config.yaml ConnectorConfig.
--   Uniqueness constraint ensures exactly one state row per connector.
--
-- last_cursor        TEXT
--   Opaque cursor value whose meaning is connector-specific.
--   Examples:
--     FileNet  → ISO-8601 datetime of last modified document fetched
--     S3       → ETag or LastModified of last object processed
--     composite → metadata store watermark (e.g. MinIO object key prefix)
--   NULL on first run (connector has never successfully polled).
--
-- last_poll_at       TIMESTAMPTZ
--   Wall-clock timestamp of the last completed poll cycle.
--   NULL on first run.
--
-- updated_at         TIMESTAMPTZ NOT NULL DEFAULT NOW()
--   Auto-updated by trigger on every UPDATE.

CREATE TABLE IF NOT EXISTS connector_state (
    id                  BIGSERIAL        PRIMARY KEY,
    connector_config_id VARCHAR(128)     NOT NULL UNIQUE,
    last_cursor         TEXT,
    last_poll_at        TIMESTAMPTZ,
    updated_at          TIMESTAMPTZ      NOT NULL DEFAULT NOW()
);

-- Keep updated_at current automatically.
CREATE OR REPLACE FUNCTION connector_state_set_updated_at()
RETURNS TRIGGER AS $$
BEGIN
    NEW.updated_at = NOW();
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_connector_state_updated_at ON connector_state;

CREATE TRIGGER trg_connector_state_updated_at
    BEFORE UPDATE ON connector_state
    FOR EACH ROW EXECUTE FUNCTION connector_state_set_updated_at();

COMMENT ON TABLE connector_state IS
    'Poll cursor / watermark tracking for IngestionGatewayService Poll trigger path.';
COMMENT ON COLUMN connector_state.connector_config_id IS
    'Matches the id field in workflow-config.yaml ConnectorConfig.';
COMMENT ON COLUMN connector_state.last_cursor IS
    'Opaque connector-specific watermark (e.g. ISO-8601 datetime for FileNet).';
COMMENT ON COLUMN connector_state.last_poll_at IS
    'Timestamp of last completed poll cycle. NULL on first run.';
