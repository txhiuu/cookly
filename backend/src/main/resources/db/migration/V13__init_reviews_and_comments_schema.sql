-- ============================================================================
-- Cookly Database Schema — V13: Recipe Reviews, Ratings & 2-Level Comments
-- Phase / WP: Batch 05 / WP05-5.1A
-- Note: Preserves V1-V12 untouched; strictly scopes to reviews & comments
--       (Community & Moderation Reports belong to V14 / WP05-5.1B).
-- ============================================================================

CREATE TABLE reviews (
    id                UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    recipe_id         UUID        NOT NULL,
    user_id           UUID        NOT NULL,
    rating            SMALLINT    NOT NULL,
    comment           TEXT        NULL,
    moderation_status VARCHAR(30) NOT NULL DEFAULT 'VISIBLE',
    moderation_reason TEXT        NULL,
    moderated_by      UUID        NULL,
    moderated_at      TIMESTAMPTZ NULL,
    version           BIGINT      NOT NULL DEFAULT 0,
    deleted_at        TIMESTAMPTZ NULL,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_reviews_recipe
        FOREIGN KEY (recipe_id) REFERENCES recipes (id) ON DELETE CASCADE,
    CONSTRAINT fk_reviews_user
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT fk_reviews_moderated_by
        FOREIGN KEY (moderated_by) REFERENCES users (id) ON DELETE SET NULL,
    CONSTRAINT ck_reviews_rating
        CHECK (rating BETWEEN 1 AND 5),
    CONSTRAINT ck_reviews_moderation_status
        CHECK (moderation_status IN ('VISIBLE', 'HIDDEN_BY_MODERATION')),
    CONSTRAINT ck_reviews_version
        CHECK (version >= 0)
);

-- At most one active (non-soft-deleted) review per (recipe_id, user_id).
CREATE UNIQUE INDEX uq_reviews_recipe_user_active
    ON reviews (recipe_id, user_id)
    WHERE deleted_at IS NULL;

-- Public review listing and SQL recompute index for visible reviews
CREATE INDEX idx_reviews_recipe_visible
    ON reviews (recipe_id, created_at DESC, id ASC)
    WHERE deleted_at IS NULL AND moderation_status = 'VISIBLE';

CREATE INDEX idx_reviews_recipe_visible_rating
    ON reviews (recipe_id, rating, created_at DESC, id ASC)
    WHERE deleted_at IS NULL AND moderation_status = 'VISIBLE';

CREATE INDEX idx_reviews_user_active
    ON reviews (user_id)
    WHERE deleted_at IS NULL;

CREATE TABLE comments (
    id                UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    recipe_id         UUID        NOT NULL,
    author_id         UUID        NOT NULL,
    parent_id         UUID        NULL,
    content           TEXT        NULL,
    lifecycle_status  VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    moderation_reason TEXT        NULL,
    moderated_by      UUID        NULL,
    moderated_at      TIMESTAMPTZ NULL,
    edited_at         TIMESTAMPTZ NULL,
    version           BIGINT      NOT NULL DEFAULT 0,
    deleted_at        TIMESTAMPTZ NULL,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_comments_recipe
        FOREIGN KEY (recipe_id) REFERENCES recipes (id) ON DELETE CASCADE,
    CONSTRAINT fk_comments_author
        FOREIGN KEY (author_id) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT fk_comments_moderated_by
        FOREIGN KEY (moderated_by) REFERENCES users (id) ON DELETE SET NULL,
    -- Composite uniqueness + FK enforces at the database layer that a reply
    -- must always target a parent belonging to the exact same recipe.
    CONSTRAINT uq_comments_id_recipe
        UNIQUE (id, recipe_id),
    CONSTRAINT fk_comments_parent_same_recipe
        FOREIGN KEY (parent_id, recipe_id) REFERENCES comments (id, recipe_id) ON DELETE CASCADE,
    CONSTRAINT ck_comments_not_self_parent
        CHECK (parent_id IS NULL OR parent_id <> id),
    CONSTRAINT ck_comments_lifecycle_status
        CHECK (lifecycle_status IN ('ACTIVE', 'DELETED_PLACEHOLDER', 'HIDDEN_BY_MODERATION', 'DELETED')),
    CONSTRAINT ck_comments_active_content
        CHECK (lifecycle_status <> 'ACTIVE' OR (content IS NOT NULL AND LENGTH(TRIM(content)) > 0)),
    CONSTRAINT ck_comments_deleted_consistency
        CHECK (
            (lifecycle_status = 'DELETED' AND deleted_at IS NOT NULL)
            OR (lifecycle_status <> 'DELETED' AND deleted_at IS NULL)
        ),
    CONSTRAINT ck_comments_version
        CHECK (version >= 0)
);

-- Root comments listing (newest first, deterministic tie-breaker id ASC)
CREATE INDEX idx_comments_recipe_root_visible
    ON comments (recipe_id, created_at DESC, id ASC)
    WHERE parent_id IS NULL AND deleted_at IS NULL AND lifecycle_status <> 'DELETED';

-- Batch loading replies under root comments (chronological oldest first, id ASC)
CREATE INDEX idx_comments_parent_visible
    ON comments (parent_id, created_at ASC, id ASC)
    WHERE parent_id IS NOT NULL AND deleted_at IS NULL AND lifecycle_status <> 'DELETED';

CREATE INDEX idx_comments_author_id
    ON comments (author_id);
