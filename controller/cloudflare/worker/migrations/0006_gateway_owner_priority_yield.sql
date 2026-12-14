-- Preserve an owner's priority request while all already-sent community SMS attempts safely settle.
ALTER TABLE dm_gateway_dispatch_state ADD COLUMN priority_user_id TEXT REFERENCES dm_users(id);
ALTER TABLE dm_gateway_dispatch_state ADD COLUMN priority_gateway_id TEXT REFERENCES dm_gateways(id);
