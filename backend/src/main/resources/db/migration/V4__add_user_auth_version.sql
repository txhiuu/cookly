-- =============================================================================
-- V4: Add monotonic auth_version to users for immediate Access Token revocation
-- Cookly - Batch 02 / WP04-C2
-- =============================================================================

ALTER TABLE users
    ADD COLUMN auth_version BIGINT NOT NULL DEFAULT 0,
    ADD CONSTRAINT ck_users_auth_version_non_negative CHECK (auth_version >= 0);
