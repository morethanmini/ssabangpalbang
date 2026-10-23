-- BE-039 V52: existing companies stay unpublished; no commercial policy defaults.
ALTER TABLE business_account
    ADD COLUMN status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
    ADD COLUMN deleted_at TIMESTAMPTZ,
    ADD COLUMN deleted_by_member_id BIGINT REFERENCES member(id),
    ADD CONSTRAINT ck_business_status CHECK (status IN ('DRAFT', 'PENDING_REVIEW', 'ACTIVE', 'SUSPENDED', 'EXPIRED')),
    ADD CONSTRAINT ck_business_deleted_actor CHECK (
        (deleted_at IS NULL AND deleted_by_member_id IS NULL)
        OR (deleted_at IS NOT NULL AND deleted_by_member_id IS NOT NULL)
    );

CREATE INDEX idx_business_managed_visible ON business_account (id DESC)
    WHERE business_name IS NOT NULL AND deleted_at IS NULL;

ALTER TABLE business_audit_log
    ADD COLUMN from_status VARCHAR(20),
    ADD COLUMN to_status VARCHAR(20),
    ADD COLUMN reason VARCHAR(500);
ALTER TABLE business_audit_log DROP CONSTRAINT ck_business_audit_action;
ALTER TABLE business_audit_log ADD CONSTRAINT ck_business_audit_action CHECK (
    action IN ('CREATE_DRAFT', 'CREATE_BUSINESS', 'UPDATE_BUSINESS', 'CHANGE_BUSINESS_STATUS', 'DELETE_BUSINESS')
);
ALTER TABLE business_audit_log ADD CONSTRAINT ck_business_audit_statuses CHECK (
    (from_status IS NULL OR from_status IN ('DRAFT', 'PENDING_REVIEW', 'ACTIVE', 'SUSPENDED', 'EXPIRED'))
    AND (to_status IS NULL OR to_status IN ('DRAFT', 'PENDING_REVIEW', 'ACTIVE', 'SUSPENDED', 'EXPIRED'))
);
ALTER TABLE business_audit_log ADD CONSTRAINT ck_business_audit_lifecycle CHECK (
    action NOT IN ('CHANGE_BUSINESS_STATUS', 'DELETE_BUSINESS')
    OR (business_version IS NOT NULL AND from_status IS NOT NULL
        AND reason IS NOT NULL AND length(btrim(reason)) BETWEEN 1 AND 500
        AND ((action = 'CHANGE_BUSINESS_STATUS' AND to_status IS NOT NULL AND from_status <> to_status)
             OR (action = 'DELETE_BUSINESS' AND to_status IS NULL)))
);
