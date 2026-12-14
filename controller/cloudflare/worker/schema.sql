PRAGMA foreign_keys = ON;

CREATE TABLE IF NOT EXISTS dm_users (
  id TEXT PRIMARY KEY,
  auth_subject TEXT NOT NULL UNIQUE,
  created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now'))
);

CREATE TABLE IF NOT EXISTS dm_tenants (
  id TEXT PRIMARY KEY,
  display_name TEXT NOT NULL,
  created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now'))
);

CREATE TABLE IF NOT EXISTS dm_tenant_memberships (
  tenant_id TEXT NOT NULL REFERENCES dm_tenants(id) ON DELETE CASCADE,
  user_id TEXT NOT NULL REFERENCES dm_users(id) ON DELETE CASCADE,
  role TEXT NOT NULL CHECK(role IN ('OWNER','ADMIN','MEMBER')),
  created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now')),
  PRIMARY KEY(tenant_id,user_id)
);

CREATE TABLE IF NOT EXISTS dm_tenant_device_access (
  tenant_id TEXT NOT NULL REFERENCES dm_tenants(id) ON DELETE CASCADE,
  canonical_device_id TEXT NOT NULL,
  access_state TEXT NOT NULL DEFAULT 'ACTIVE' CHECK(access_state IN ('ACTIVE','REVOKED')),
  granted_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now')),
  updated_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now')),
  PRIMARY KEY(tenant_id,canonical_device_id)
);

CREATE TABLE IF NOT EXISTS dm_gateways (
  id TEXT PRIMARY KEY,
  owner_user_id TEXT NOT NULL REFERENCES dm_users(id),
  display_name TEXT NOT NULL,
  credential_hash TEXT NOT NULL UNIQUE,
  installation_key_hash TEXT UNIQUE,
  health_state TEXT NOT NULL DEFAULT 'NOT_READY' CHECK(health_state IN ('READY','OFFLINE','NOT_READY','QUARANTINED')),
  accept_pool_jobs INTEGER NOT NULL DEFAULT 1 CHECK(accept_pool_jobs IN (0,1)),
  app_version TEXT,
  sms_permission_ready INTEGER NOT NULL DEFAULT 0,
  inbox_read_ready INTEGER NOT NULL DEFAULT 0,
  telephony_ready INTEGER NOT NULL DEFAULT 0,
  network_ready INTEGER NOT NULL DEFAULT 0,
  worker_service_running INTEGER NOT NULL DEFAULT 0,
  outbound_sms_enabled INTEGER NOT NULL DEFAULT 0,
  selected_sim_ready INTEGER NOT NULL DEFAULT 0,
  dispatch_readiness_reported INTEGER NOT NULL DEFAULT 0,
  heartbeat_at TEXT,
  last_successful_3030_at TEXT,
  quarantined_reason TEXT,
  revoked_at TEXT,
  ready_since TEXT,
  cancellation_cooldown_until TEXT,
  created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now')),
  updated_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now'))
);

CREATE TABLE IF NOT EXISTS dm_check_batches (
  id TEXT PRIMARY KEY,
  tenant_id TEXT NOT NULL,
  requested_by_user_id TEXT NOT NULL,
  client_idempotency_key TEXT NOT NULL,
  app_edition TEXT NOT NULL DEFAULT 'GATEWAY' CHECK(app_edition='GATEWAY'),
  app_version TEXT,
  status TEXT NOT NULL DEFAULT 'QUEUED' CHECK(status IN ('QUEUED','RUNNING','COMPLETED','PARTIAL','FAILED','CANCELLED')),
  total_jobs INTEGER NOT NULL DEFAULT 0,
  completed_jobs INTEGER NOT NULL DEFAULT 0,
  failed_jobs INTEGER NOT NULL DEFAULT 0,
  created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now')),
  updated_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now')),
  request_fingerprint TEXT NOT NULL,
  cancellation_requested_at TEXT,
  cancelled_at TEXT,
  cancelled_by_user_id TEXT REFERENCES dm_users(id),
  cancellation_reason TEXT,
  assigned_gateway_id TEXT REFERENCES dm_gateways(id),
  assignment_updated_at TEXT,
  processing_started_at TEXT,
  FOREIGN KEY(tenant_id,requested_by_user_id) REFERENCES dm_tenant_memberships(tenant_id,user_id),
  UNIQUE(tenant_id,requested_by_user_id,client_idempotency_key),
  UNIQUE(id,tenant_id,requested_by_user_id)
);

CREATE TABLE IF NOT EXISTS dm_check_jobs (
  id TEXT PRIMARY KEY,
  batch_id TEXT NOT NULL REFERENCES dm_check_batches(id) ON DELETE CASCADE,
  tenant_id TEXT NOT NULL,
  requested_by_user_id TEXT NOT NULL,
  canonical_device_id TEXT NOT NULL,
  query_profile TEXT NOT NULL,
  preferred_gateway_id TEXT REFERENCES dm_gateways(id),
  state TEXT NOT NULL DEFAULT 'QUEUED' CHECK(state IN ('QUEUED','LEASED','SENDING','AWAITING_REPLY','RETRY_PENDING','COMPLETED','FAILED','CANCELLED','AMBIGUOUS')),
  attempt_count INTEGER NOT NULL DEFAULT 0,
  max_attempts INTEGER NOT NULL DEFAULT 2,
  enqueued_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now')),
  updated_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now')),
  quarantine_started_at TEXT,
  quarantine_expires_at TEXT,
  failure_code TEXT,
  active_attempt_id TEXT,
  last_failed_gateway_id TEXT REFERENCES dm_gateways(id),
  FOREIGN KEY(tenant_id,requested_by_user_id) REFERENCES dm_tenant_memberships(tenant_id,user_id),
  FOREIGN KEY(tenant_id,canonical_device_id) REFERENCES dm_tenant_device_access(tenant_id,canonical_device_id),
  FOREIGN KEY(batch_id,tenant_id,requested_by_user_id) REFERENCES dm_check_batches(id,tenant_id,requested_by_user_id)
);

CREATE TABLE IF NOT EXISTS dm_job_attempts (
  id TEXT PRIMARY KEY,
  job_id TEXT NOT NULL REFERENCES dm_check_jobs(id) ON DELETE CASCADE,
  gateway_id TEXT NOT NULL REFERENCES dm_gateways(id),
  attempt_number INTEGER NOT NULL,
  lease_token_hash TEXT NOT NULL UNIQUE,
  state TEXT NOT NULL CHECK(state IN ('LEASED','SENDING','AWAITING_REPLY','COMPLETED','SEND_FAILED','TIMED_OUT','AMBIGUOUS','REJECTED')),
  leased_at TEXT NOT NULL,
  lease_expires_at TEXT NOT NULL,
  send_started_at TEXT,
  sms_sent_at TEXT,
  reply_deadline_at TEXT,
  reply_received_at TEXT,
  completed_at TEXT,
  failure_code TEXT,
  quarantine_started_at TEXT,
  quarantine_expires_at TEXT,
  created_at TEXT NOT NULL,
  UNIQUE(job_id,attempt_number)
);

CREATE TABLE IF NOT EXISTS dm_daily_sms_results (
  id TEXT PRIMARY KEY,
  tenant_id TEXT NOT NULL REFERENCES dm_tenants(id),
  canonical_device_id TEXT NOT NULL,
  business_date TEXT NOT NULL,
  checked_at TEXT NOT NULL,
  received_at TEXT NOT NULL,
  values_json TEXT NOT NULL,
  gateway_id TEXT NOT NULL REFERENCES dm_gateways(id),
  job_id TEXT NOT NULL REFERENCES dm_check_jobs(id),
  attempt_id TEXT NOT NULL UNIQUE REFERENCES dm_job_attempts(id),
  parser_version TEXT NOT NULL,
  created_at TEXT NOT NULL,
  UNIQUE(tenant_id,canonical_device_id,business_date)
);

CREATE TABLE IF NOT EXISTS dm_gateway_attempt_cancellations (
  attempt_id TEXT PRIMARY KEY REFERENCES dm_job_attempts(id),
  job_id TEXT NOT NULL REFERENCES dm_check_jobs(id),
  gateway_id TEXT NOT NULL REFERENCES dm_gateways(id),
  outcome TEXT NOT NULL CHECK(outcome IN ('CANCELLED_BEFORE_SEND','CANCELLED_AFTER_SEND','BLOCKED_QUARANTINED')),
  reason TEXT,
  cooldown_until TEXT,
  created_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS dm_gateway_audit_events (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  tenant_id TEXT,
  actor_user_id TEXT,
  gateway_id TEXT,
  job_id TEXT,
  event_type TEXT NOT NULL,
  details TEXT NOT NULL DEFAULT '{}',
  created_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS dm_gateway_health_events (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  gateway_id TEXT NOT NULL REFERENCES dm_gateways(id) ON DELETE CASCADE,
  previous_state TEXT,
  new_state TEXT NOT NULL,
  event_at TEXT NOT NULL,
  app_version TEXT
);

CREATE TABLE IF NOT EXISTS dm_tenant_queue_snapshots (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  tenant_id TEXT NOT NULL REFERENCES dm_tenants(id) ON DELETE CASCADE,
  captured_at TEXT NOT NULL,
  snapshot_minute TEXT NOT NULL,
  pending_devices INTEGER NOT NULL DEFAULT 0,
  waiting_devices INTEGER NOT NULL DEFAULT 0,
  active_devices INTEGER NOT NULL DEFAULT 0,
  waiting_requests INTEGER NOT NULL DEFAULT 0,
  active_requests INTEGER NOT NULL DEFAULT 0,
  ready_gateways INTEGER NOT NULL DEFAULT 0,
  busy_gateways INTEGER NOT NULL DEFAULT 0,
  UNIQUE(tenant_id,snapshot_minute)
);

CREATE TABLE IF NOT EXISTS dm_controller_operators (
  user_id TEXT PRIMARY KEY REFERENCES dm_users(id) ON DELETE CASCADE,
  active INTEGER NOT NULL DEFAULT 1
);

CREATE TABLE IF NOT EXISTS dm_tenant_dispatch_state (
  tenant_id TEXT PRIMARY KEY REFERENCES dm_tenants(id) ON DELETE CASCADE,
  last_served_at TEXT,
  updated_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS dm_requester_dispatch_state (
  tenant_id TEXT NOT NULL,
  requested_by_user_id TEXT NOT NULL,
  last_served_at TEXT,
  updated_at TEXT NOT NULL,
  PRIMARY KEY(tenant_id,requested_by_user_id),
  FOREIGN KEY(tenant_id,requested_by_user_id) REFERENCES dm_tenant_memberships(tenant_id,user_id) ON DELETE CASCADE
);

CREATE TABLE IF NOT EXISTS dm_gateway_enrollment_limits (
  ip_hash TEXT NOT NULL,
  bucket_day TEXT NOT NULL,
  attempts INTEGER NOT NULL DEFAULT 0,
  updated_at TEXT NOT NULL,
  PRIMARY KEY(ip_hash,bucket_day)
);
CREATE INDEX IF NOT EXISTS idx_gateway_enrollment_limits_day
  ON dm_gateway_enrollment_limits(bucket_day);

CREATE INDEX IF NOT EXISTS idx_gateway_owner ON dm_gateways(owner_user_id,created_at);
CREATE INDEX IF NOT EXISTS idx_gateway_ready ON dm_gateways(health_state,accept_pool_jobs,heartbeat_at);
CREATE INDEX IF NOT EXISTS idx_gateway_cooldown ON dm_gateways(cancellation_cooldown_until);
CREATE INDEX IF NOT EXISTS idx_batch_tenant_user ON dm_check_batches(tenant_id,requested_by_user_id,created_at);
CREATE INDEX IF NOT EXISTS idx_batch_gateway_queue ON dm_check_batches(assigned_gateway_id,status,created_at);
CREATE INDEX IF NOT EXISTS idx_jobs_batch ON dm_check_jobs(batch_id,enqueued_at);
CREATE INDEX IF NOT EXISTS idx_jobs_tenant_queue ON dm_check_jobs(tenant_id,state,enqueued_at);
CREATE INDEX IF NOT EXISTS idx_attempt_gateway_state ON dm_job_attempts(gateway_id,state,lease_expires_at);
CREATE INDEX IF NOT EXISTS idx_attempt_job ON dm_job_attempts(job_id,attempt_number);
CREATE INDEX IF NOT EXISTS idx_daily_result_lookup ON dm_daily_sms_results(tenant_id,canonical_device_id,business_date);
CREATE INDEX IF NOT EXISTS idx_health_gateway_time ON dm_gateway_health_events(gateway_id,event_at);
CREATE INDEX IF NOT EXISTS idx_snapshots_tenant_time ON dm_tenant_queue_snapshots(tenant_id,captured_at);
CREATE INDEX IF NOT EXISTS idx_snapshots_captured_at ON dm_tenant_queue_snapshots(captured_at);
CREATE INDEX IF NOT EXISTS idx_daily_results_business_date ON dm_daily_sms_results(business_date);

-- Mirror the PostgreSQL active-device-entitlement trigger at the D1 boundary.
CREATE TRIGGER IF NOT EXISTS dm_check_job_active_device_access_insert
BEFORE INSERT ON dm_check_jobs
WHEN NOT EXISTS (
  SELECT 1 FROM dm_tenant_device_access
  WHERE tenant_id=NEW.tenant_id
    AND canonical_device_id=NEW.canonical_device_id
    AND access_state='ACTIVE'
)
BEGIN
  SELECT RAISE(ABORT,'device is not actively authorized for this tenant');
END;

CREATE TRIGGER IF NOT EXISTS dm_check_job_active_device_access_update
BEFORE UPDATE OF tenant_id,canonical_device_id ON dm_check_jobs
WHEN (OLD.tenant_id<>NEW.tenant_id OR OLD.canonical_device_id<>NEW.canonical_device_id)
 AND NOT EXISTS (
  SELECT 1 FROM dm_tenant_device_access
  WHERE tenant_id=NEW.tenant_id
    AND canonical_device_id=NEW.canonical_device_id
    AND access_state='ACTIVE'
 )
BEGIN
  SELECT RAISE(ABORT,'device is not actively authorized for this tenant');
END;

CREATE TABLE IF NOT EXISTS dm_gateway_dispatch_state (
  singleton_id INTEGER PRIMARY KEY CHECK(singleton_id=1),
  active_user_id TEXT REFERENCES dm_users(id),
  last_user_id TEXT REFERENCES dm_users(id),
  turn_started_at TEXT,
  quiet_until TEXT,
  priority_user_id TEXT REFERENCES dm_users(id),
  priority_gateway_id TEXT REFERENCES dm_gateways(id),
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

CREATE TABLE IF NOT EXISTS dm_user_notifications (id INTEGER PRIMARY KEY AUTOINCREMENT,user_id TEXT NOT NULL REFERENCES dm_users(id) ON DELETE CASCADE,batch_id TEXT,title TEXT NOT NULL,message TEXT NOT NULL,action_required INTEGER NOT NULL DEFAULT 0 CHECK(action_required IN(0,1)),created_at TEXT NOT NULL,read_at TEXT);
CREATE INDEX IF NOT EXISTS idx_user_notifications ON dm_user_notifications(user_id,created_at DESC);

CREATE INDEX IF NOT EXISTS idx_check_jobs_quarantine_expiry ON dm_check_jobs(state,quarantine_expires_at);
