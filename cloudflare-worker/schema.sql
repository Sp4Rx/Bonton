-- Bonton Cloudflare D1 Edge Schema (Optimized for Cloudflare Free Tier)
-- Uses an indexed autoincrement server_seq cursor so clients pull only new delta rows.

CREATE TABLE IF NOT EXISTS groups_registry (
  group_id TEXT PRIMARY KEY,
  secret_hash TEXT NOT NULL,
  -- Per-group request-signing token (HMAC-derived from the group secret; cannot decrypt data).
  auth_token TEXT,
  created_at_ms INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS ledger_ops (
  server_seq INTEGER PRIMARY KEY AUTOINCREMENT,
  op_id TEXT NOT NULL UNIQUE,
  group_id TEXT NOT NULL,
  entity_type TEXT NOT NULL,
  entity_id TEXT NOT NULL,
  op_type TEXT NOT NULL,
  payload_json TEXT NOT NULL,
  hlc_physical_ms INTEGER NOT NULL,
  hlc_logical INTEGER NOT NULL,
  node_id TEXT NOT NULL,
  hlc_key TEXT NOT NULL,
  author_member_id TEXT NOT NULL,
  received_at_ms INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_ledger_ops_group_seq
  ON ledger_ops (group_id, server_seq);

-- Fixed-window rate limiting counters (bucket = "<scope>:<id>:<window_start_ms>").
CREATE TABLE IF NOT EXISTS rate_limits (
  bucket TEXT PRIMARY KEY,
  window_start_ms INTEGER NOT NULL,
  count INTEGER NOT NULL DEFAULT 0
);

CREATE INDEX IF NOT EXISTS idx_rate_limits_window
  ON rate_limits (window_start_ms);
