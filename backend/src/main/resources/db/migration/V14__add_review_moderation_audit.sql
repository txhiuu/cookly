-- ============================================================================
-- Cookly Database Schema — V14: Admin Review Restore Moderation Audit (R1-OPEN-01)
-- Phase / WP: Batch 05 / WP05-5.1B (Strictly isolated to moderation_logs extension)
-- Note: Preserves V1-V13 and V8 immutability trigger untouched. Adds nullable
--       review_id FK and dual-branch status/action constraints so existing recipe
--       audit entries stay strict while review restores record RESTORE_REVIEW.
-- ============================================================================

ALTER TABLE moderation_logs
    ADD COLUMN review_id UUID NULL;

ALTER TABLE moderation_logs
    ADD CONSTRAINT fk_moderation_logs_review
        FOREIGN KEY (review_id) REFERENCES reviews (id) ON DELETE RESTRICT;

ALTER TABLE moderation_logs
    DROP CONSTRAINT ck_moderation_logs_action;

ALTER TABLE moderation_logs
    DROP CONSTRAINT ck_moderation_logs_from_status;

ALTER TABLE moderation_logs
    DROP CONSTRAINT ck_moderation_logs_to_status;

ALTER TABLE moderation_logs
    ADD CONSTRAINT ck_moderation_logs_action
        CHECK (
            (review_id IS NULL AND action IN (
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
            ))
            OR (review_id IS NOT NULL AND action IN ('RESTORE_REVIEW'))
        );

ALTER TABLE moderation_logs
    ADD CONSTRAINT ck_moderation_logs_from_status
        CHECK (
            (review_id IS NULL AND (
                from_status IS NULL OR from_status IN ('DRAFT', 'PENDING_REVIEW', 'PUBLISHED', 'REJECTED', 'ARCHIVED')
            ))
            OR (review_id IS NOT NULL AND from_status IN ('HIDDEN_BY_MODERATION'))
        );

ALTER TABLE moderation_logs
    ADD CONSTRAINT ck_moderation_logs_to_status
        CHECK (
            (review_id IS NULL AND to_status IN ('DRAFT', 'PENDING_REVIEW', 'PUBLISHED', 'REJECTED', 'ARCHIVED'))
            OR (review_id IS NOT NULL AND to_status IN ('VISIBLE'))
        );

CREATE INDEX idx_moderation_logs_review_created
    ON moderation_logs (review_id, created_at DESC, id DESC)
    WHERE review_id IS NOT NULL;
