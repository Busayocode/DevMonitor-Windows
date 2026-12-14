-- Support low-cost daily retention cleanup for date-only and timestamp history tables.
CREATE INDEX IF NOT EXISTS idx_snapshots_captured_at
  ON dm_tenant_queue_snapshots(captured_at);
CREATE INDEX IF NOT EXISTS idx_daily_results_business_date
  ON dm_daily_sms_results(business_date);
