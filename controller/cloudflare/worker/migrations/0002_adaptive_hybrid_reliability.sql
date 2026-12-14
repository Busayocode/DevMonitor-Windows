-- DevMonitor Gateway: adaptive multi-worker claims, requester-turn cooldown and quality recovery.
-- Apply once to an existing D1 database. Fresh databases receive the same objects via schema.sql.
ALTER TABLE dm_check_jobs ADD COLUMN last_failed_gateway_id TEXT REFERENCES dm_gateways(id);

CREATE TABLE IF NOT EXISTS dm_gateway_dispatch_state (
  singleton_id INTEGER PRIMARY KEY CHECK(singleton_id=1),
  active_user_id TEXT REFERENCES dm_users(id),
  last_user_id TEXT REFERENCES dm_users(id),
  turn_started_at TEXT,
  quiet_until TEXT,
  updated_at TEXT NOT NULL
);
INSERT OR IGNORE INTO dm_gateway_dispatch_state(singleton_id,updated_at)
VALUES(1,strftime('%Y-%m-%dT%H:%M:%fZ','now'));

CREATE TABLE IF NOT EXISTS dm_batch_gateway_exclusions (
  batch_id TEXT NOT NULL REFERENCES dm_check_batches(id) ON DELETE CASCADE,
  gateway_id TEXT NOT NULL REFERENCES dm_gateways(id) ON DELETE CASCADE,
  requested_by_user_id TEXT NOT NULL REFERENCES dm_users(id),
  reason TEXT,
  created_at TEXT NOT NULL,
  PRIMARY KEY(batch_id,gateway_id)
);

CREATE TABLE IF NOT EXISTS dm_gateway_quality_state (
  gateway_id TEXT PRIMARY KEY REFERENCES dm_gateways(id) ON DELETE CASCADE,
  quality_state TEXT NOT NULL DEFAULT 'HEALTHY'
    CHECK(quality_state IN ('HEALTHY','SUSPECT','SUSPENDED','PROBATION')),
  suspended_until TEXT,
  consecutive_valid INTEGER NOT NULL DEFAULT 0,
  updated_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS dm_gateway_quality_events (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  gateway_id TEXT NOT NULL REFERENCES dm_gateways(id) ON DELETE CASCADE,
  tenant_id TEXT NOT NULL REFERENCES dm_tenants(id) ON DELETE CASCADE,
  job_id TEXT NOT NULL REFERENCES dm_check_jobs(id) ON DELETE CASCADE,
  canonical_device_id TEXT NOT NULL,
  query_profile TEXT NOT NULL,
  attempt_id TEXT NOT NULL UNIQUE REFERENCES dm_job_attempts(id) ON DELETE CASCADE,
  outcome TEXT NOT NULL CHECK(outcome IN ('VALID','INVALID')),
  reason TEXT,
  created_at TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_gateway_quality_recent
  ON dm_gateway_quality_events(gateway_id,created_at DESC);
CREATE INDEX IF NOT EXISTS idx_gateway_quality_peer
  ON dm_gateway_quality_events(tenant_id,created_at DESC,outcome);
CREATE INDEX IF NOT EXISTS idx_batch_gateway_exclusions
  ON dm_batch_gateway_exclusions(batch_id,gateway_id);
CREATE INDEX IF NOT EXISTS idx_jobs_retry_exclusion
  ON dm_check_jobs(requested_by_user_id,state,last_failed_gateway_id,enqueued_at);
