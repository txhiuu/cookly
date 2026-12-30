-- =============================================================================
-- V11: Add monotonic admin_version to users for Admin User Management concurrency
-- Cookly - Batch 04 / WP04-E2A
-- =============================================================================

ALTER TABLE users
    ADD COLUMN admin_version BIGINT NOT NULL DEFAULT 0,
    ADD CONSTRAINT ck_users_admin_version_non_negative CHECK (admin_version >= 0);
