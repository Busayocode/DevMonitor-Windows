-- Track whether a Gateway is truly running and able to accept new SMS work.
ALTER TABLE dm_gateways ADD COLUMN worker_service_running INTEGER NOT NULL DEFAULT 0;
ALTER TABLE dm_gateways ADD COLUMN outbound_sms_enabled INTEGER NOT NULL DEFAULT 0;
ALTER TABLE dm_gateways ADD COLUMN selected_sim_ready INTEGER NOT NULL DEFAULT 0;
