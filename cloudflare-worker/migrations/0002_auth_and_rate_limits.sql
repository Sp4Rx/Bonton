-- Upgrade an existing (v1) Bonton D1 database to signed requests + rate limiting.
-- Fresh installs can just apply schema.sql instead.
ALTER TABLE groups_registry ADD COLUMN auth_token TEXT;

CREATE TABLE IF NOT EXISTS rate_limits (
  bucket TEXT PRIMARY KEY,
  window_start_ms INTEGER NOT NULL,
  count INTEGER NOT NULL DEFAULT 0
);

CREATE INDEX IF NOT EXISTS idx_rate_limits_window
  ON rate_limits (window_start_ms);
