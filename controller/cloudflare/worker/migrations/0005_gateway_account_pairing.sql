CREATE TABLE IF NOT EXISTS dm_gateway_pairing_codes (
  id TEXT PRIMARY KEY,
  gateway_id TEXT NOT NULL REFERENCES dm_gateways(id) ON DELETE CASCADE,
  code_hash TEXT NOT NULL UNIQUE,
  expires_at TEXT NOT NULL,
  used_at TEXT,
  created_at TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_gateway_pairing_gateway
  ON dm_gateway_pairing_codes(gateway_id,created_at DESC);
CREATE INDEX IF NOT EXISTS idx_gateway_pairing_expiry
  ON dm_gateway_pairing_codes(expires_at,used_at);
