-- BE-052: additive operating facts; leave applied moderation/audit CHECKs and history unchanged.
-- No inferred expiry for existing records. Old readers require delivery disabled during rollback/mixed rollout.
ALTER TABLE property_listing ADD COLUMN lifecycle JSONB NOT NULL DEFAULT '{}'::jsonb;
ALTER TABLE property_listing ADD CONSTRAINT ck_listing_lifecycle_object CHECK (jsonb_typeof(lifecycle)='object');
