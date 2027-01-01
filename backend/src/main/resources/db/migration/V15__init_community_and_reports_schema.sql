-- ============================================================================
-- Cookly Database Schema — V15: Community Showcase, Media Scope & Reports
-- Phase / WP: Batch 05 / WP05-5.1B
-- Note: Extends media_assets scope for COMMUNITY_POST_IMAGE, initializes
--       community_posts / community_post_images / community_post_comments,
--       creates typed moderation_reports (NO cooldown — R1-OPEN-02 DEFERRED),
--       and enforces DB-level immutability on report_moderation_logs.
-- ============================================================================

-- 1. Extend media_assets allowed scope with COMMUNITY_POST_IMAGE
ALTER TABLE media_assets
    DROP CONSTRAINT ck_media_assets_scope;

ALTER TABLE media_assets
    ADD CONSTRAINT ck_media_assets_scope
        CHECK (asset_scope IN ('RECIPE_IMAGE', 'CATEGORY_IMAGE', 'INGREDIENT_IMAGE', 'COMMUNITY_POST_IMAGE'));

-- 2. Recipe-linked Community Showcase Posts (no standalone social feed/follow/chat)
CREATE TABLE community_posts (
    id                    UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    recipe_id             UUID         NOT NULL,
    author_id             UUID         NOT NULL,
    recipe_title_snapshot VARCHAR(200) NOT NULL,
    title                 VARCHAR(200) NULL,
    content               TEXT         NOT NULL,
    status                VARCHAR(30)  NOT NULL DEFAULT 'ACTIVE',
    moderation_reason     TEXT         NULL,
    moderated_by          UUID         NULL,
    moderated_at          TIMESTAMPTZ  NULL,
    edited_at             TIMESTAMPTZ  NULL,
    version               BIGINT       NOT NULL DEFAULT 0,
    deleted_at            TIMESTAMPTZ  NULL,
    created_at            TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at            TIMESTAMPTZ  NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_community_posts_recipe
        FOREIGN KEY (recipe_id) REFERENCES recipes (id) ON DELETE RESTRICT,
    CONSTRAINT fk_community_posts_author
        FOREIGN KEY (author_id) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT fk_community_posts_moderated_by
        FOREIGN KEY (moderated_by) REFERENCES users (id) ON DELETE SET NULL,
    CONSTRAINT ck_community_posts_recipe_title_not_blank
        CHECK (LENGTH(TRIM(recipe_title_snapshot)) > 0),
    CONSTRAINT ck_community_posts_title_not_blank
        CHECK (title IS NULL OR LENGTH(TRIM(title)) > 0),
    CONSTRAINT ck_community_posts_content_not_blank
        CHECK (LENGTH(TRIM(content)) > 0),
    CONSTRAINT ck_community_posts_status
        CHECK (status IN ('ACTIVE', 'HIDDEN_BY_MODERATION', 'DELETED')),
    CONSTRAINT ck_community_posts_deleted_consistency
        CHECK (
            (status = 'DELETED' AND deleted_at IS NOT NULL)
            OR (status <> 'DELETED' AND deleted_at IS NULL)
        ),
    CONSTRAINT ck_community_posts_version
        CHECK (version >= 0)
);

CREATE INDEX idx_community_posts_active_created
    ON community_posts (created_at DESC, id ASC)
    WHERE deleted_at IS NULL AND status = 'ACTIVE';

CREATE INDEX idx_community_posts_recipe_active
    ON community_posts (recipe_id, created_at DESC, id ASC)
    WHERE deleted_at IS NULL AND status = 'ACTIVE';

CREATE INDEX idx_community_posts_author_active
    ON community_posts (author_id, created_at DESC, id ASC)
    WHERE deleted_at IS NULL AND status <> 'DELETED';

-- 3. Community Post Images (0..4 bound through MediaAssetBindingService)
CREATE TABLE community_post_images (
    id                   UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    post_id              UUID         NOT NULL,
    image_url            VARCHAR(500) NOT NULL,
    cloudinary_public_id VARCHAR(255) NOT NULL,
    display_order        INTEGER      NOT NULL DEFAULT 0,
    created_at           TIMESTAMPTZ  NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_community_post_images_post
        FOREIGN KEY (post_id) REFERENCES community_posts (id) ON DELETE CASCADE,
    CONSTRAINT ck_community_post_images_url_not_blank
        CHECK (LENGTH(TRIM(image_url)) > 0),
    CONSTRAINT ck_community_post_images_public_id_not_blank
        CHECK (LENGTH(TRIM(cloudinary_public_id)) > 0),
    CONSTRAINT ck_community_post_images_display_order
        CHECK (display_order BETWEEN 0 AND 3),
    CONSTRAINT uq_community_post_images_post_order
        UNIQUE (post_id, display_order),
    CONSTRAINT uq_community_post_images_post_public_id
        UNIQUE (post_id, cloudinary_public_id)
);

CREATE INDEX idx_community_post_images_public_id
    ON community_post_images (cloudinary_public_id);

-- 4. Community Post 2-Level Comments (mirrors V13 comments invariants)
CREATE TABLE community_post_comments (
    id                UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    post_id           UUID        NOT NULL,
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

    CONSTRAINT fk_community_post_comments_post
        FOREIGN KEY (post_id) REFERENCES community_posts (id) ON DELETE CASCADE,
    CONSTRAINT fk_community_post_comments_author
        FOREIGN KEY (author_id) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT fk_community_post_comments_moderated_by
        FOREIGN KEY (moderated_by) REFERENCES users (id) ON DELETE SET NULL,
    CONSTRAINT uq_community_post_comments_id_post
        UNIQUE (id, post_id),
    CONSTRAINT fk_community_post_comments_parent_same_post
        FOREIGN KEY (parent_id, post_id) REFERENCES community_post_comments (id, post_id) ON DELETE CASCADE,
    CONSTRAINT ck_community_post_comments_not_self_parent
        CHECK (parent_id IS NULL OR parent_id <> id),
    CONSTRAINT ck_community_post_comments_lifecycle_status
        CHECK (lifecycle_status IN ('ACTIVE', 'DELETED_PLACEHOLDER', 'HIDDEN_BY_MODERATION', 'DELETED')),
    CONSTRAINT ck_community_post_comments_active_content
        CHECK (lifecycle_status <> 'ACTIVE' OR (content IS NOT NULL AND LENGTH(TRIM(content)) > 0)),
    CONSTRAINT ck_community_post_comments_deleted_consistency
        CHECK (
            (lifecycle_status = 'DELETED' AND deleted_at IS NOT NULL)
            OR (lifecycle_status <> 'DELETED' AND deleted_at IS NULL)
        ),
    CONSTRAINT ck_community_post_comments_version
        CHECK (version >= 0)
);

CREATE INDEX idx_community_post_comments_root_visible
    ON community_post_comments (post_id, created_at DESC, id ASC)
    WHERE parent_id IS NULL AND deleted_at IS NULL AND lifecycle_status <> 'DELETED';

CREATE INDEX idx_community_post_comments_parent_visible
    ON community_post_comments (parent_id, created_at ASC, id ASC)
    WHERE parent_id IS NOT NULL AND deleted_at IS NULL AND lifecycle_status <> 'DELETED';

CREATE INDEX idx_community_post_comments_author_id
    ON community_post_comments (author_id);

-- 5. Content Moderation Reports (5 typed ON DELETE RESTRICT targets; NO cooldown)
CREATE TABLE moderation_reports (
    id                           UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    reporter_id                  UUID        NOT NULL,
    target_type                  VARCHAR(30) NOT NULL,
    target_recipe_id             UUID        NULL,
    target_review_id             UUID        NULL,
    target_comment_id            UUID        NULL,
    target_community_comment_id  UUID        NULL,
    target_community_post_id     UUID        NULL,
    target_author_id             UUID        NOT NULL,
    target_content_snapshot      TEXT        NOT NULL,
    reason_type                  VARCHAR(30) NOT NULL,
    reason_detail                TEXT        NULL,
    status                       VARCHAR(30) NOT NULL DEFAULT 'OPEN',
    resolution_action            VARCHAR(30) NULL,
    resolution_note              TEXT        NULL,
    resolved_by                  UUID        NULL,
    resolved_at                  TIMESTAMPTZ NULL,
    version                      BIGINT      NOT NULL DEFAULT 0,
    created_at                   TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at                   TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_moderation_reports_reporter
        FOREIGN KEY (reporter_id) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT fk_moderation_reports_target_recipe
        FOREIGN KEY (target_recipe_id) REFERENCES recipes (id) ON DELETE RESTRICT,
    CONSTRAINT fk_moderation_reports_target_review
        FOREIGN KEY (target_review_id) REFERENCES reviews (id) ON DELETE RESTRICT,
    CONSTRAINT fk_moderation_reports_target_comment
        FOREIGN KEY (target_comment_id) REFERENCES comments (id) ON DELETE RESTRICT,
    CONSTRAINT fk_moderation_reports_target_community_comment
        FOREIGN KEY (target_community_comment_id) REFERENCES community_post_comments (id) ON DELETE RESTRICT,
    CONSTRAINT fk_moderation_reports_target_community_post
        FOREIGN KEY (target_community_post_id) REFERENCES community_posts (id) ON DELETE RESTRICT,
    CONSTRAINT fk_moderation_reports_target_author
        FOREIGN KEY (target_author_id) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT fk_moderation_reports_resolved_by
        FOREIGN KEY (resolved_by) REFERENCES users (id) ON DELETE SET NULL,
    CONSTRAINT ck_moderation_reports_target_type
        CHECK (target_type IN ('RECIPE', 'REVIEW', 'COMMENT', 'COMMUNITY_COMMENT', 'COMMUNITY_POST')),
    CONSTRAINT ck_moderation_reports_single_target
        CHECK (
            (target_type = 'RECIPE'
                AND target_recipe_id IS NOT NULL
                AND target_review_id IS NULL
                AND target_comment_id IS NULL
                AND target_community_comment_id IS NULL
                AND target_community_post_id IS NULL)
            OR (target_type = 'REVIEW'
                AND target_recipe_id IS NULL
                AND target_review_id IS NOT NULL
                AND target_comment_id IS NULL
                AND target_community_comment_id IS NULL
                AND target_community_post_id IS NULL)
            OR (target_type = 'COMMENT'
                AND target_recipe_id IS NULL
                AND target_review_id IS NULL
                AND target_comment_id IS NOT NULL
                AND target_community_comment_id IS NULL
                AND target_community_post_id IS NULL)
            OR (target_type = 'COMMUNITY_COMMENT'
                AND target_recipe_id IS NULL
                AND target_review_id IS NULL
                AND target_comment_id IS NULL
                AND target_community_comment_id IS NOT NULL
                AND target_community_post_id IS NULL)
            OR (target_type = 'COMMUNITY_POST'
                AND target_recipe_id IS NULL
                AND target_review_id IS NULL
                AND target_comment_id IS NULL
                AND target_community_comment_id IS NULL
                AND target_community_post_id IS NOT NULL)
        ),
    CONSTRAINT ck_moderation_reports_no_self_report
        CHECK (reporter_id <> target_author_id),
    CONSTRAINT ck_moderation_reports_snapshot_not_blank
        CHECK (LENGTH(TRIM(target_content_snapshot)) > 0),
    CONSTRAINT ck_moderation_reports_reason_type
        CHECK (reason_type IN (
            'SPAM',
            'ABUSE_HARASSMENT',
            'OFFENSIVE_LANGUAGE',
            'INCORRECT_RECIPE_INFO',
            'COPYRIGHT',
            'INAPPROPRIATE_IMAGE',
            'OTHER'
        )),
    CONSTRAINT ck_moderation_reports_status
        CHECK (status IN ('OPEN', 'IN_REVIEW', 'RESOLVED_HIDDEN', 'RESOLVED_DISMISSED')),
    CONSTRAINT ck_moderation_reports_resolution_action
        CHECK (resolution_action IS NULL OR resolution_action IN ('HIDE_TARGET', 'ARCHIVE_RECIPE', 'DISMISS')),
    CONSTRAINT ck_moderation_reports_resolution_consistency
        CHECK (
            (status IN ('OPEN', 'IN_REVIEW')
                AND resolution_action IS NULL
                AND resolved_by IS NULL
                AND resolved_at IS NULL)
            OR (status = 'RESOLVED_HIDDEN'
                AND resolution_action IN ('HIDE_TARGET', 'ARCHIVE_RECIPE')
                AND resolved_by IS NOT NULL
                AND resolved_at IS NOT NULL)
            OR (status = 'RESOLVED_DISMISSED'
                AND resolution_action = 'DISMISS'
                AND resolved_by IS NOT NULL
                AND resolved_at IS NOT NULL)
        ),
    CONSTRAINT ck_moderation_reports_version
        CHECK (version >= 0)
);

CREATE UNIQUE INDEX uq_reports_open_recipe
    ON moderation_reports (reporter_id, target_recipe_id)
    WHERE target_recipe_id IS NOT NULL AND status IN ('OPEN', 'IN_REVIEW');

CREATE UNIQUE INDEX uq_reports_open_review
    ON moderation_reports (reporter_id, target_review_id)
    WHERE target_review_id IS NOT NULL AND status IN ('OPEN', 'IN_REVIEW');

CREATE UNIQUE INDEX uq_reports_open_comment
    ON moderation_reports (reporter_id, target_comment_id)
    WHERE target_comment_id IS NOT NULL AND status IN ('OPEN', 'IN_REVIEW');

CREATE UNIQUE INDEX uq_reports_open_community_comment
    ON moderation_reports (reporter_id, target_community_comment_id)
    WHERE target_community_comment_id IS NOT NULL AND status IN ('OPEN', 'IN_REVIEW');

CREATE UNIQUE INDEX uq_reports_open_community_post
    ON moderation_reports (reporter_id, target_community_post_id)
    WHERE target_community_post_id IS NOT NULL AND status IN ('OPEN', 'IN_REVIEW');

CREATE INDEX idx_moderation_reports_status_created
    ON moderation_reports (status, created_at ASC, id ASC);

CREATE INDEX idx_moderation_reports_target_type_status
    ON moderation_reports (target_type, status, created_at ASC, id ASC);

CREATE INDEX idx_moderation_reports_reporter
    ON moderation_reports (reporter_id, created_at DESC, id ASC);

-- 6. Immutable Report Moderation Audit Logs
CREATE TABLE report_moderation_logs (
    id                        UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    moderation_report_id      UUID        NOT NULL,
    actor_id                  UUID        NOT NULL,
    action                    VARCHAR(30) NOT NULL,
    from_status               VARCHAR(30) NOT NULL,
    to_status                 VARCHAR(30) NOT NULL,
    note                      TEXT        NULL,
    target_snapshot_at_action TEXT        NULL,
    created_at                TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_report_moderation_logs_report
        FOREIGN KEY (moderation_report_id) REFERENCES moderation_reports (id) ON DELETE RESTRICT,
    CONSTRAINT fk_report_moderation_logs_actor
        FOREIGN KEY (actor_id) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT ck_report_moderation_logs_action
        CHECK (action IN ('START_REVIEW', 'HIDE_TARGET', 'ARCHIVE_RECIPE', 'DISMISS')),
    CONSTRAINT ck_report_moderation_logs_from_status
        CHECK (from_status IN ('OPEN', 'IN_REVIEW')),
    CONSTRAINT ck_report_moderation_logs_to_status
        CHECK (to_status IN ('IN_REVIEW', 'RESOLVED_HIDDEN', 'RESOLVED_DISMISSED'))
);

CREATE INDEX idx_report_moderation_logs_report_created
    ON report_moderation_logs (moderation_report_id, created_at DESC, id DESC);

CREATE OR REPLACE FUNCTION prevent_report_moderation_logs_mutation()
RETURNS TRIGGER AS $$
BEGIN
    RAISE EXCEPTION 'report_moderation_logs is append-only and immutable: % operations are forbidden', TG_OP
        USING ERRCODE = '55000';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_report_moderation_logs_immutable
    BEFORE UPDATE OR DELETE ON report_moderation_logs
    FOR EACH ROW
    EXECUTE FUNCTION prevent_report_moderation_logs_mutation();
