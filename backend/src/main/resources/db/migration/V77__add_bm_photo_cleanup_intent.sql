-- Reserve derivative upload keys before remote PUT; recover cleanup after cancellation or lost verify responses.
CREATE TABLE bm_photo_cleanup_intent (
    id UUID PRIMARY KEY,
    asset_id UUID NOT NULL REFERENCES bm_photo_asset(id),
    upload_key VARCHAR(500) NOT NULL UNIQUE,
    final_key VARCHAR(500),
    content_type VARCHAR(30) NOT NULL CHECK(content_type IN ('image/jpeg','image/png')),
    size_bytes BIGINT NOT NULL CHECK(size_bytes BETWEEN 1 AND 10485760),
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    temp_deleted_at TIMESTAMPTZ,
    final_deleted_at TIMESTAMPTZ
);
CREATE INDEX idx_bm_photo_intent_cleanup ON bm_photo_cleanup_intent(asset_id,expires_at);
