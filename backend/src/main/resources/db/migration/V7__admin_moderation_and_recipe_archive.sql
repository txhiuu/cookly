-- =============================================================================
-- V7: Recipe Archive Lifecycle, Optimistic Locking & Immutable Moderation Logs
-- Cookly - Batch 04 / WP04-B
-- =============================================================================

ALTER TABLE recipes
    DROP CONSTRAINT ck_recipes_status;

ALTER TABLE recipes
    ADD CONSTRAINT ck_recipes_status
        CHECK (status IN ('DRAFT', 'PENDING_REVIEW', 'PUBLISHED', 'REJECTED', 'ARCHIVED'));

ALTER TABLE recipes
    ADD COLUMN archived_at TIMESTAMPTZ,
    ADD COLUMN version BIGINT NOT NULL DEFAULT 0,
    ADD CONSTRAINT ck_recipes_version_non_neg CHECK (version >= 0);

CREATE INDEX idx_recipes_deleted_at
    ON recipes (deleted_at)
    WHERE deleted_at IS NOT NULL;

CREATE INDEX idx_recipes_archived_at
    ON recipes (archived_at DESC)
    WHERE status = 'ARCHIVED' AND deleted_at IS NULL;

CREATE TABLE moderation_logs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    recipe_id UUID NOT NULL,
    actor_id UUID NOT NULL,
    action VARCHAR(30) NOT NULL,
    from_status VARCHAR(25),
    to_status VARCHAR(25) NOT NULL,
    reason TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_moderation_logs_recipe FOREIGN KEY (recipe_id) REFERENCES recipes (id) ON DELETE CASCADE,
    CONSTRAINT fk_moderation_logs_actor FOREIGN KEY (actor_id) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT ck_moderation_logs_action CHECK (
        action IN (
            'CREATE',
            'SUBMIT_REVIEW',
            'EDIT',
            'PUBLISH',
            'REJECT',
            'ARCHIVE',
            'UNARCHIVE',
            'RESTORE',
            'SOFT_DELETE',
            'IMPORT_CREATE',
            'IMPORT_UPDATE'
        )
    ),
    CONSTRAINT ck_moderation_logs_from_status CHECK (
        from_status IS NULL
        OR from_status IN ('DRAFT', 'PENDING_REVIEW', 'PUBLISHED', 'REJECTED', 'ARCHIVED')
    ),
    CONSTRAINT ck_moderation_logs_to_status CHECK (
        to_status IN ('DRAFT', 'PENDING_REVIEW', 'PUBLISHED', 'REJECTED', 'ARCHIVED')
    )
);

CREATE INDEX idx_moderation_logs_recipe_created
    ON moderation_logs (recipe_id, created_at DESC, id DESC);

CREATE INDEX idx_moderation_logs_actor_created
    ON moderation_logs (actor_id, created_at DESC);
