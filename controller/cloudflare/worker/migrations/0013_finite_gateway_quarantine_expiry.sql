-- Give ambiguous/quarantined requester jobs a finite, auditable safety window.
ALTER TABLE dm_check_jobs ADD COLUMN quarantine_started_at TEXT;
ALTER TABLE dm_check_jobs ADD COLUMN quarantine_expires_at TEXT;
ALTER TABLE dm_check_jobs ADD COLUMN failure_code TEXT;

ALTER TABLE dm_job_attempts ADD COLUMN quarantine_started_at TEXT;
ALTER TABLE dm_job_attempts ADD COLUMN quarantine_expires_at TEXT;

-- Existing ambiguous jobs start their ten-minute window from their last transition
-- timestamp. Preserve the active attempt identity; do not requeue or resend it.
UPDATE dm_check_jobs
SET quarantine_started_at=COALESCE(quarantine_started_at,updated_at),
    quarantine_expires_at=COALESCE(quarantine_expires_at,strftime('%Y-%m-%dT%H:%M:%fZ',updated_at,'+10 minutes')),
    failure_code=COALESCE(failure_code,'POSSIBLE_SEND_OR_REPLY_TIMEOUT')
WHERE state='AMBIGUOUS';

UPDATE dm_job_attempts
SET quarantine_started_at=COALESCE(quarantine_started_at,(SELECT j.quarantine_started_at FROM dm_check_jobs j WHERE j.active_attempt_id=dm_job_attempts.id)),
    quarantine_expires_at=COALESCE(quarantine_expires_at,(SELECT j.quarantine_expires_at FROM dm_check_jobs j WHERE j.active_attempt_id=dm_job_attempts.id))
WHERE state='AMBIGUOUS';

CREATE INDEX IF NOT EXISTS idx_check_jobs_quarantine_expiry
  ON dm_check_jobs(state,quarantine_expires_at);
