-- Bonton Cloudflare D1 Edge Schema (Optimized for Cloudflare Free Tier)
-- Uses an indexed autoincrement server_seq cursor so clients pull only new delta rows.

CREATE TABLE IF NOT EXISTS groups_registry (
  group_id TEXT PRIMARY KEY,
  secret_hash TEXT NOT NULL,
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
