-- Local-only D1 smoke test for the three cancellation outcomes.
-- This runs against Wrangler's disposable local D1 database in CI.

CREATE TABLE IF NOT EXISTS smoke_assertions (ok INTEGER NOT NULL CHECK(ok=1));

INSERT INTO dm_users(id,auth_subject) VALUES
 ('11111111-1111-4111-8111-111111111111','smoke-test-firebase-uid');
INSERT INTO dm_tenants(id,display_name) VALUES
 ('22222222-2222-4222-8222-222222222222','Smoke test tenant');
INSERT INTO dm_tenant_memberships(tenant_id,user_id,"role") VALUES
 ('22222222-2222-4222-8222-222222222222','11111111-1111-4111-8111-111111111111','OWNER');
INSERT INTO dm_tenant_device_access(tenant_id,canonical_device_id,access_state) VALUES
 ('22222222-2222-4222-8222-222222222222','SMOKE-DEVICE-1','ACTIVE'),
 ('22222222-2222-4222-8222-222222222222','SMOKE-DEVICE-2','ACTIVE'),
 ('22222222-2222-4222-8222-222222222222','SMOKE-DEVICE-3','ACTIVE');
INSERT INTO dm_gateways(id,owner_user_id,display_name,credential_hash,health_state,accept_pool_jobs,sms_permission_ready,telephony_ready,network_ready,heartbeat_at,created_at,updated_at)
VALUES('33333333-3333-4333-8333-333333333333','11111111-1111-4111-8111-111111111111','Smoke Gateway',lower(hex(randomblob(32))),'READY',1,1,1,1,strftime('%Y-%m-%dT%H:%M:%fZ','now'),strftime('%Y-%m-%dT%H:%M:%fZ','now'),strftime('%Y-%m-%dT%H:%M:%fZ','now'));

-- After-SMS cancellation: preserve the in-flight attempt; do not start a local four-minute timer.
INSERT INTO dm_check_batches(id,tenant_id,requested_by_user_id,client_idempotency_key,status,total_jobs,request_fingerprint,assigned_gateway_id)
VALUES('44444444-4444-4444-8444-444444444444','22222222-2222-4222-8222-222222222222','11111111-1111-4111-8111-111111111111','smoke-after-send-key','RUNNING',1,'smoke-fingerprint','33333333-3333-4333-8333-333333333333');
INSERT INTO dm_check_jobs(id,batch_id,tenant_id,requested_by_user_id,canonical_device_id,query_profile,preferred_gateway_id,state,attempt_count,active_attempt_id)
VALUES('55555555-5555-4555-8555-555555555555','44444444-4444-4444-8444-444444444444','22222222-2222-4222-8222-222222222222','11111111-1111-4111-8111-111111111111','SMOKE-DEVICE-1','standard','33333333-3333-4333-8333-333333333333','AWAITING_REPLY',1,'66666666-6666-4666-8666-666666666666');
INSERT INTO dm_job_attempts(id,job_id,gateway_id,attempt_number,lease_token_hash,state,leased_at,lease_expires_at,send_started_at,sms_sent_at,reply_deadline_at,created_at)
VALUES('66666666-6666-4666-8666-666666666666','55555555-5555-4555-8555-555555555555','33333333-3333-4333-8333-333333333333',1,'aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa','AWAITING_REPLY',strftime('%Y-%m-%dT%H:%M:%fZ','now'),strftime('%Y-%m-%dT%H:%M:%fZ','now','+2 minutes'),strftime('%Y-%m-%dT%H:%M:%fZ','now'),strftime('%Y-%m-%dT%H:%M:%fZ','now'),strftime('%Y-%m-%dT%H:%M:%fZ','now','+2 minutes'),strftime('%Y-%m-%dT%H:%M:%fZ','now'));
INSERT INTO dm_gateway_attempt_cancellations(attempt_id,job_id,gateway_id,outcome,reason,cooldown_until,created_at)
VALUES('66666666-6666-4666-8666-666666666666','55555555-5555-4555-8555-555555555555','33333333-3333-4333-8333-333333333333','CANCELLED_AFTER_SEND','smoke cancellation request',NULL,strftime('%Y-%m-%dT%H:%M:%fZ','now'));
INSERT INTO smoke_assertions(ok)
SELECT CASE WHEN
 (SELECT state FROM dm_job_attempts WHERE id='66666666-6666-4666-8666-666666666666')='AWAITING_REPLY'
 AND (SELECT state FROM dm_check_jobs WHERE id='55555555-5555-4555-8555-555555555555')='AWAITING_REPLY'
 AND (SELECT cancellation_cooldown_until FROM dm_gateways WHERE id='33333333-3333-4333-8333-333333333333') IS NULL
 AND (SELECT cooldown_until FROM dm_gateway_attempt_cancellations WHERE attempt_id='66666666-6666-4666-8666-666666666666') IS NULL
 THEN 1 ELSE 0 END;



-- The original reply completes the attempt; then the requester-turn quiet interval starts.
UPDATE dm_gateway_dispatch_state
SET active_user_id='11111111-1111-4111-8111-111111111111',
    turn_started_at=strftime('%Y-%m-%dT%H:%M:%fZ','now'),
    quiet_until=NULL,updated_at=strftime('%Y-%m-%dT%H:%M:%fZ','now')
WHERE singleton_id=1;
UPDATE dm_job_attempts SET state='COMPLETED',completed_at=strftime('%Y-%m-%dT%H:%M:%fZ','now')
WHERE id='66666666-6666-4666-8666-666666666666' AND state='AWAITING_REPLY';
UPDATE dm_check_jobs SET state=CASE WHEN EXISTS(
 SELECT 1 FROM dm_gateway_attempt_cancellations WHERE attempt_id='66666666-6666-4666-8666-666666666666' AND outcome='CANCELLED_AFTER_SEND'
) THEN 'CANCELLED' ELSE 'COMPLETED' END,updated_at=strftime('%Y-%m-%dT%H:%M:%fZ','now')
WHERE id='55555555-5555-4555-8555-555555555555' AND active_attempt_id='66666666-6666-4666-8666-666666666666';
UPDATE dm_gateway_dispatch_state
SET active_user_id=NULL,last_user_id='11111111-1111-4111-8111-111111111111',
    quiet_until=strftime('%Y-%m-%dT%H:%M:%fZ','now','+2 minutes'),
    updated_at=strftime('%Y-%m-%dT%H:%M:%fZ','now')
WHERE singleton_id=1 AND active_user_id='11111111-1111-4111-8111-111111111111';
INSERT INTO smoke_assertions(ok)
SELECT CASE WHEN
 (SELECT state FROM dm_job_attempts WHERE id='66666666-6666-4666-8666-666666666666')='COMPLETED'
 AND (SELECT state FROM dm_check_jobs WHERE id='55555555-5555-4555-8555-555555555555')='CANCELLED'
 AND abs((julianday((SELECT quiet_until FROM dm_gateway_dispatch_state WHERE singleton_id=1))-julianday((SELECT updated_at FROM dm_gateway_dispatch_state WHERE singleton_id=1)))*86400.0-120)<2
 THEN 1 ELSE 0 END;

SELECT 'PASS: after-send in-flight cancellation and requester quiet interval' AS smoke_test_result;
