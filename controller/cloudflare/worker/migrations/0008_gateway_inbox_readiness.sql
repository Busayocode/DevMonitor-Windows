-- Distinguish system-inbox recovery permission from SMS send/receive readiness.
ALTER TABLE dm_gateways ADD COLUMN inbox_read_ready INTEGER NOT NULL DEFAULT 0;
