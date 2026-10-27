-- Administrator-owned BM photos. No member file_meta changes and no public delivery grants.
CREATE TABLE bm_photo_collection (
    id UUID PRIMARY KEY,
    campaign_id BIGINT UNIQUE REFERENCES presale_campaign(id),
    partner_id BIGINT UNIQUE REFERENCES partner_profile(id),
    listing_id BIGINT UNIQUE REFERENCES property_listing(id),
    current_revision BIGINT CHECK(current_revision > 0),
    managed BOOLEAN NOT NULL DEFAULT FALSE,
    row_version BIGINT NOT NULL DEFAULT 0 CHECK(row_version >= 0),
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT ck_bm_photo_one_target CHECK(num_nonnulls(campaign_id,partner_id,listing_id)=1),
    CONSTRAINT ck_bm_photo_managed CHECK(managed=(current_revision IS NOT NULL))
);

CREATE TABLE bm_photo_asset (
    id UUID PRIMARY KEY,
    collection_id UUID NOT NULL REFERENCES bm_photo_collection(id),
    uploader_admin_id BIGINT NOT NULL REFERENCES admin_account(id),
    state VARCHAR(20) NOT NULL CHECK(state IN ('PENDING','VERIFYING','READY','FAILED','EXPIRED','CANCELLED')),
    original_name VARCHAR(255) NOT NULL,
    content_type VARCHAR(30) NOT NULL CHECK(content_type IN ('image/jpeg','image/png')),
    size_bytes BIGINT NOT NULL CHECK(size_bytes BETWEEN 1 AND 10485760),
    upload_key VARCHAR(500),
    original_key VARCHAR(500),
    safe_key VARCHAR(500),
    prepared_upload_url TEXT,
    prepared_headers JSONB CHECK(prepared_headers IS NULL OR jsonb_typeof(prepared_headers)='object'),
    upload_url_expires_at TIMESTAMPTZ,
    safe_content_type VARCHAR(30) CHECK(safe_content_type IN ('image/jpeg','image/png')),
    safe_size_bytes BIGINT CHECK(safe_size_bytes BETWEEN 1 AND 10485760),
    sha256 VARCHAR(64),
    width INTEGER CHECK(width>0),
    height INTEGER CHECK(height>0),
    verification_token UUID,
    lease_until TIMESTAMPTZ,
    raw_deleted_at TIMESTAMPTZ,
    safe_deleted_at TIMESTAMPTZ,
    row_version BIGINT NOT NULL DEFAULT 0 CHECK(row_version >= 0),
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ,
    UNIQUE(id,collection_id),
    CONSTRAINT ck_bm_photo_ready CHECK(state<>'READY' OR safe_key IS NOT NULL AND safe_content_type IS NOT NULL
        AND safe_size_bytes IS NOT NULL AND sha256 IS NOT NULL AND length(sha256)=64 AND width IS NOT NULL
        AND height IS NOT NULL AND width::BIGINT*height<=24000000),
    CONSTRAINT ck_bm_photo_verify_lease CHECK((state='VERIFYING')=(verification_token IS NOT NULL AND lease_until IS NOT NULL))
);
CREATE UNIQUE INDEX uq_bm_photo_upload_key ON bm_photo_asset(upload_key) WHERE upload_key IS NOT NULL;
CREATE UNIQUE INDEX uq_bm_photo_safe_key ON bm_photo_asset(safe_key) WHERE safe_key IS NOT NULL;
CREATE INDEX idx_bm_photo_cleanup ON bm_photo_asset(expires_at,id);
CREATE INDEX idx_bm_photo_collection_asset ON bm_photo_asset(collection_id,id);

CREATE TABLE bm_photo_revision (
    collection_id UUID NOT NULL REFERENCES bm_photo_collection(id),
    revision BIGINT NOT NULL CHECK(revision>0),
    representative_asset_id UUID,
    actor_admin_id BIGINT NOT NULL REFERENCES admin_account(id),
    target_version BIGINT NOT NULL CHECK(target_version>=0),
    details_revision BIGINT NOT NULL CHECK(details_revision>0),
    reason VARCHAR(500) NOT NULL CHECK(length(btrim(reason))>0),
    created_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY(collection_id,revision),
    UNIQUE(collection_id,target_version),
    FOREIGN KEY(representative_asset_id,collection_id) REFERENCES bm_photo_asset(id,collection_id)
);
CREATE TABLE bm_photo_revision_item (
    collection_id UUID NOT NULL,
    revision BIGINT NOT NULL,
    position INTEGER NOT NULL CHECK(position BETWEEN 0 AND 19),
    asset_id UUID NOT NULL,
    rights_evidence VARCHAR(500),
    PRIMARY KEY(collection_id,revision,position),
    UNIQUE(collection_id,revision,asset_id),
    FOREIGN KEY(collection_id,revision) REFERENCES bm_photo_revision(collection_id,revision),
    FOREIGN KEY(asset_id,collection_id) REFERENCES bm_photo_asset(id,collection_id)
);
ALTER TABLE bm_photo_collection ADD CONSTRAINT fk_bm_photo_current_revision
    FOREIGN KEY(id,current_revision) REFERENCES bm_photo_revision(collection_id,revision) DEFERRABLE INITIALLY DEFERRED;

CREATE TABLE bm_photo_operation (
    id UUID PRIMARY KEY,
    collection_id UUID NOT NULL REFERENCES bm_photo_collection(id),
    actor_admin_id BIGINT NOT NULL REFERENCES admin_account(id),
    kind VARCHAR(20) NOT NULL CHECK(kind IN ('PREPARE','COMPLETE','APPLY')),
    client_request_id UUID NOT NULL,
    fingerprint VARCHAR(64) NOT NULL CHECK(length(fingerprint)=64),
    state VARCHAR(20) NOT NULL CHECK(state IN ('PENDING','COMPLETE','FAILED')),
    result JSONB CHECK(result IS NULL OR jsonb_typeof(result)='object'),
    asset_id UUID,
    created_at TIMESTAMPTZ NOT NULL,
    UNIQUE(collection_id,actor_admin_id,kind,client_request_id),
    FOREIGN KEY(asset_id,collection_id) REFERENCES bm_photo_asset(id,collection_id)
);

CREATE FUNCTION bm_photo_reject_history_change() RETURNS TRIGGER LANGUAGE plpgsql AS $body$
BEGIN
    RAISE EXCEPTION 'BM photo revisions are immutable' USING ERRCODE='23514';
END;
$body$;
CREATE TRIGGER bm_photo_revision_immutable BEFORE UPDATE OR DELETE ON bm_photo_revision
    FOR EACH ROW EXECUTE FUNCTION bm_photo_reject_history_change();
CREATE TRIGGER bm_photo_revision_item_immutable BEFORE UPDATE OR DELETE ON bm_photo_revision_item
    FOR EACH ROW EXECUTE FUNCTION bm_photo_reject_history_change();
