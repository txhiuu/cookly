-- WP05-5.4A: Same-Transaction In-App Notifications & Deduplication Schema (OPD-09 / ADR-043)

CREATE TABLE notifications (
    id              UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id         UUID         NOT NULL,
    actor_id        UUID         NULL,
    event_type      VARCHAR(40)  NOT NULL,
    title           VARCHAR(180) NOT NULL,
    message         VARCHAR(500) NOT NULL,
    reference_type  VARCHAR(30)  NOT NULL,
    reference_id    UUID         NOT NULL,
    action_url      VARCHAR(300) NULL,
    dedup_key       VARCHAR(160) NULL,
    is_read         BOOLEAN      NOT NULL DEFAULT FALSE,
    read_at         TIMESTAMPTZ  NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_notifications_user
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT fk_notifications_actor
        FOREIGN KEY (actor_id) REFERENCES users (id) ON DELETE SET NULL,
    CONSTRAINT ck_notifications_no_self
        CHECK (actor_id IS NULL OR actor_id <> user_id),
    CONSTRAINT ck_notifications_event_type
        CHECK (event_type IN (
            'RECIPE_PUBLISHED',
            'RECIPE_REJECTED',
            'RECIPE_ARCHIVED',
            'REVIEW_CREATED',
            'COMMENT_CREATED',
            'COMMENT_REPLIED',
            'COMMUNITY_POST_COMMENTED',
            'CONTENT_HIDDEN_BY_MODERATION',
            'REPORT_RESOLVED',
            'REPORT_DISMISSED'
        )),
    CONSTRAINT ck_notifications_reference_type
        CHECK (reference_type IN (
            'RECIPE',
            'REVIEW',
            'COMMENT',
            'COMMUNITY_POST',
            'COMMUNITY_COMMENT',
            'MODERATION_REPORT'
        )),
    CONSTRAINT ck_notifications_title_not_blank
        CHECK (LENGTH(TRIM(title)) > 0),
    CONSTRAINT ck_notifications_message_not_blank
        CHECK (LENGTH(TRIM(message)) > 0),
    CONSTRAINT ck_notifications_dedup_key_not_blank
        CHECK (dedup_key IS NULL OR LENGTH(TRIM(dedup_key)) > 0),
    CONSTRAINT ck_notifications_read_consistency
        CHECK ((is_read = FALSE AND read_at IS NULL) OR (is_read = TRUE AND read_at IS NOT NULL))
);

CREATE UNIQUE INDEX uq_notifications_dedup
    ON notifications (user_id, dedup_key)
    WHERE dedup_key IS NOT NULL;

CREATE INDEX idx_notifications_user_unread
    ON notifications (user_id, created_at DESC, id DESC)
    WHERE is_read = FALSE;

CREATE INDEX idx_notifications_user_created
    ON notifications (user_id, created_at DESC, id DESC);

CREATE INDEX idx_notifications_cleanup_read
    ON notifications (created_at ASC)
    WHERE is_read = TRUE;
