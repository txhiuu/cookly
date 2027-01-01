-- ============================================================================
-- Cookly Database Schema — V12: Favorites & 1:1 Recipe Engagement Statistics
-- Phase / WP: Batch 05 / WP05-X1 (Legacy Core Gap Closure)
-- Note: Preserves V1-V11 untouched; initializes 1:1 recipe_engagement_stats
--       so interaction counters never mutate recipes.version / ETag.
-- ============================================================================

CREATE TABLE favorites (
    id         UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id    UUID        NOT NULL,
    recipe_id  UUID        NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_favorites_user
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT fk_favorites_recipe
        FOREIGN KEY (recipe_id) REFERENCES recipes (id) ON DELETE CASCADE,
    CONSTRAINT uq_favorites_user_recipe
        UNIQUE (user_id, recipe_id)
);

CREATE INDEX idx_favorites_user_created
    ON favorites (user_id, created_at DESC, id ASC);

CREATE INDEX idx_favorites_recipe_id
    ON favorites (recipe_id);

CREATE TABLE recipe_engagement_stats (
    recipe_id      UUID          PRIMARY KEY,
    favorite_count BIGINT        NOT NULL DEFAULT 0,
    review_count   INTEGER       NOT NULL DEFAULT 0,
    rating_sum     BIGINT        NOT NULL DEFAULT 0,
    average_rating NUMERIC(3, 2) NOT NULL DEFAULT 0.00,
    updated_at     TIMESTAMPTZ   NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_recipe_engagement_stats_recipe
        FOREIGN KEY (recipe_id) REFERENCES recipes (id) ON DELETE CASCADE,
    CONSTRAINT ck_recipe_engagement_stats_favorite_count
        CHECK (favorite_count >= 0),
    CONSTRAINT ck_recipe_engagement_stats_review_count
        CHECK (review_count >= 0),
    CONSTRAINT ck_recipe_engagement_stats_rating_sum
        CHECK (rating_sum >= 0),
    CONSTRAINT ck_recipe_engagement_stats_average_rating
        CHECK (average_rating >= 0.00 AND average_rating <= 5.00)
);

-- Enforce 1:1 mandatory row invariant for all existing recipes
INSERT INTO recipe_engagement_stats (recipe_id)
SELECT id
FROM recipes
ON CONFLICT (recipe_id) DO NOTHING;
