-- Preserve V49 business history; retire self-service applications without deleting their records.
-- No automatic admin grants and no agreement/advertising/billing defaults.
CREATE TABLE admin_member (
    member_id BIGINT PRIMARY KEY REFERENCES member(id),
    created_at TIMESTAMPTZ NOT NULL
);

ALTER TABLE business_account RENAME COLUMN owner_member_id TO created_by_member_id;
ALTER TABLE business_account RENAME CONSTRAINT uq_business_account_owner_request TO uq_business_account_creator_request;
ALTER TABLE business_account
    ADD COLUMN updated_by_member_id BIGINT REFERENCES member(id),
    ADD COLUMN business_name VARCHAR(150),
    ADD COLUMN business_registration_number VARCHAR(10),
    ADD COLUMN contact_name VARCHAR(100),
    ADD COLUMN contact_phone VARCHAR(30),
    ADD COLUMN contact_email VARCHAR(254),
    ADD COLUMN request_fingerprint VARCHAR(64),
    ADD COLUMN row_version BIGINT NOT NULL DEFAULT 0,
    ADD CONSTRAINT ck_business_managed_profile CHECK (
        (business_name IS NULL AND request_fingerprint IS NULL)
        OR (business_name IS NOT NULL AND contact_name IS NOT NULL AND contact_phone IS NOT NULL
            AND updated_by_member_id IS NOT NULL AND request_fingerprint IS NOT NULL)
    );

-- Old CREATE_DRAFT/application references remain historical only.
ALTER TABLE business_audit_log ALTER COLUMN application_id DROP NOT NULL;
ALTER TABLE business_audit_log ADD COLUMN business_version BIGINT;
ALTER TABLE business_audit_log DROP CONSTRAINT ck_business_audit_action;
ALTER TABLE business_audit_log ADD CONSTRAINT ck_business_audit_action
    CHECK (action IN ('CREATE_DRAFT', 'CREATE_BUSINESS', 'UPDATE_BUSINESS'));
