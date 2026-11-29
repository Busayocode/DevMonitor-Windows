-- Mark whether a Gateway app explicitly reports live dispatch readiness.
ALTER TABLE dm_gateways ADD COLUMN dispatch_readiness_reported INTEGER NOT NULL DEFAULT 0;
