-- Operation-scoped, expiring Gateway readiness challenges. Presence is separate.
CREATE TABLE IF NOT EXISTS dm_gateway_readiness_challenges (
  id TEXT PRIMARY KEY,
  batch_id TEXT NOT NULL REFERENCES dm_check_batches(id) ON DELETE CASCADE,
  gateway_id TEXT NOT NULL REFERENCES dm_gateways(id) ON DELETE CASCADE,
  state TEXT NOT NULL CHECK (state IN ('PENDING','READY','NOT_READY','EXPIRED')),
  issued_at TEXT NOT NULL,
  expires_at TEXT NOT NULL,
  responded_at TEXT,
  sms_permission_ready INTEGER,
  inbox_read_ready INTEGER,
  telephony_ready INTEGER,
  network_ready INTEGER,
  worker_service_running INTEGER,
  outbound_sms_enabled INTEGER,
  selected_sim_ready INTEGER
);
CREATE INDEX IF NOT EXISTS idx_gateway_readiness_challenges_pending ON dm_gateway_readiness_challenges(gateway_id,state,expires_at,issued_at);
CREATE INDEX IF NOT EXISTS idx_gateway_readiness_challenges_batch ON dm_gateway_readiness_challenges(batch_id,gateway_id,state,expires_at);
