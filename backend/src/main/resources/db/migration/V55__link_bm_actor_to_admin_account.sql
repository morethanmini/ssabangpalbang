-- BE-039/044 -> BE-071: preserve member history; never infer identity from equal numeric IDs.
-- No account/grant creation, actor backfill, history rewrite or public advertising enablement.
ALTER TABLE business_account
    ADD COLUMN created_by_admin_id BIGINT REFERENCES admin_account(id),
    ADD COLUMN updated_by_admin_id BIGINT REFERENCES admin_account(id),
    ADD COLUMN deleted_by_admin_id BIGINT REFERENCES admin_account(id),
    ALTER COLUMN created_by_member_id DROP NOT NULL,
    DROP CONSTRAINT ck_business_managed_profile,
    DROP CONSTRAINT ck_business_deleted_actor,
    ADD CONSTRAINT uq_business_admin_request UNIQUE (created_by_admin_id, client_request_id),
    ADD CONSTRAINT ck_business_creator_identity CHECK (
        (created_by_admin_id IS NULL) <> (created_by_member_id IS NULL)),
    ADD CONSTRAINT ck_business_managed_profile CHECK (
        (business_name IS NULL AND request_fingerprint IS NULL)
        OR (business_name IS NOT NULL AND contact_name IS NOT NULL AND contact_phone IS NOT NULL
            AND (updated_by_admin_id IS NOT NULL OR updated_by_member_id IS NOT NULL)
            AND request_fingerprint IS NOT NULL)),
    ADD CONSTRAINT ck_business_deleted_actor CHECK (
        (deleted_at IS NULL AND deleted_by_admin_id IS NULL AND deleted_by_member_id IS NULL)
        OR (deleted_at IS NOT NULL AND ((deleted_by_admin_id IS NULL) <> (deleted_by_member_id IS NULL))));

ALTER TABLE business_audit_log
    ADD COLUMN actor_admin_id BIGINT REFERENCES admin_account(id),
    ALTER COLUMN actor_member_id DROP NOT NULL,
    ADD CONSTRAINT ck_business_audit_identity CHECK ((actor_admin_id IS NULL) <> (actor_member_id IS NULL));

ALTER TABLE presale_campaign
    ADD COLUMN created_by_admin_id BIGINT REFERENCES admin_account(id),
    ADD COLUMN updated_by_admin_id BIGINT REFERENCES admin_account(id),
    ADD COLUMN deleted_by_admin_id BIGINT REFERENCES admin_account(id),
    ALTER COLUMN created_by_member_id DROP NOT NULL,
    ALTER COLUMN updated_by_member_id DROP NOT NULL,
    DROP CONSTRAINT ck_campaign_delete_actor,
    ADD CONSTRAINT uq_campaign_admin_request UNIQUE (created_by_admin_id, client_request_id),
    ADD CONSTRAINT ck_campaign_creator_identity CHECK (
        (created_by_admin_id IS NULL) <> (created_by_member_id IS NULL)),
    -- Legacy last member updater remains historical when a real admin edits the record.
    ADD CONSTRAINT ck_campaign_updater_identity CHECK (updated_by_admin_id IS NOT NULL OR updated_by_member_id IS NOT NULL),
    ADD CONSTRAINT ck_campaign_delete_actor CHECK (
        (deleted_at IS NULL AND deleted_by_admin_id IS NULL AND deleted_by_member_id IS NULL)
        OR (deleted_at IS NOT NULL AND ((deleted_by_admin_id IS NULL) <> (deleted_by_member_id IS NULL))));

ALTER TABLE presale_campaign_revision
    ADD COLUMN created_by_admin_id BIGINT REFERENCES admin_account(id),
    ALTER COLUMN created_by_member_id DROP NOT NULL,
    ADD CONSTRAINT ck_campaign_revision_identity CHECK (
        (created_by_admin_id IS NULL) <> (created_by_member_id IS NULL));

ALTER TABLE presale_campaign_audit
    ADD COLUMN actor_admin_id BIGINT REFERENCES admin_account(id),
    ALTER COLUMN actor_member_id DROP NOT NULL,
    ADD CONSTRAINT ck_campaign_audit_identity CHECK ((actor_admin_id IS NULL) <> (actor_member_id IS NULL));

-- Creator FKs already have the new composite unique index. Other admin FKs need their own indexes.
CREATE INDEX idx_business_updated_admin ON business_account(updated_by_admin_id) WHERE updated_by_admin_id IS NOT NULL;
CREATE INDEX idx_business_deleted_admin ON business_account(deleted_by_admin_id) WHERE deleted_by_admin_id IS NOT NULL;
CREATE INDEX idx_business_audit_admin ON business_audit_log(actor_admin_id) WHERE actor_admin_id IS NOT NULL;
CREATE INDEX idx_campaign_updated_admin ON presale_campaign(updated_by_admin_id) WHERE updated_by_admin_id IS NOT NULL;
CREATE INDEX idx_campaign_deleted_admin ON presale_campaign(deleted_by_admin_id) WHERE deleted_by_admin_id IS NOT NULL;
CREATE INDEX idx_campaign_revision_admin ON presale_campaign_revision(created_by_admin_id) WHERE created_by_admin_id IS NOT NULL;
CREATE INDEX idx_campaign_audit_admin ON presale_campaign_audit(actor_admin_id) WHERE actor_admin_id IS NOT NULL;
