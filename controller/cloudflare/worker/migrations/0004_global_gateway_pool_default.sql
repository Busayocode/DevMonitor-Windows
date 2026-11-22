-- Existing personal gateways join the global pool by default.
-- Gateway eligibility still requires a live heartbeat, healthy quality state,
-- phone readiness, and per-job device authorization.
UPDATE dm_gateways SET accept_pool_jobs=1 WHERE revoked_at IS NULL;
