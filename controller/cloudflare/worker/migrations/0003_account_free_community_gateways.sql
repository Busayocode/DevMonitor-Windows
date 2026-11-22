-- Account-free community gateway identity and public-enrolment throttling.
ALTER TABLE dm_gateways ADD COLUMN installation_key_hash TEXT;
CREATE UNIQUE INDEX IF NOT EXISTS idx_gateway_installation_key
  ON dm_gateways(installation_key_hash) WHERE installation_key_hash IS NOT NULL;

CREATE TABLE IF NOT EXISTS dm_gateway_enrollment_limits (
  ip_hash TEXT NOT NULL,
  bucket_day TEXT NOT NULL,
  attempts INTEGER NOT NULL DEFAULT 0,
  updated_at TEXT NOT NULL,
  PRIMARY KEY(ip_hash,bucket_day)
);

UPDATE dm_gateways SET accept_pool_jobs=1 WHERE revoked_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_gateway_enrollment_limits_day
  ON dm_gateway_enrollment_limits(bucket_day);
