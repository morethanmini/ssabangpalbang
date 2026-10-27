-- Legacy H2 service/HTTP fixtures have Flyway disabled. No photo data is inserted;
-- an empty collection table preserves legacy-mode validation. PostgreSQL tests use real V76 instead.
CREATE TABLE IF NOT EXISTS bm_photo_collection (
    id UUID PRIMARY KEY,
    campaign_id BIGINT,
    partner_id BIGINT,
    listing_id BIGINT,
    current_revision BIGINT,
    managed BOOLEAN NOT NULL DEFAULT FALSE,
    row_version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMP
);
