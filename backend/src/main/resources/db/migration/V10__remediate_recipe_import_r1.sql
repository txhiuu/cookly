-- =============================================================================
-- V10: Recipe Import State, Action/Status Partial Index & Lease Fencing (WP04-C-R1)
-- Preserves V1-V9 history intact and upgrades existing import tables safely.
-- =============================================================================

-- 1. Add fencing token column for confirm attempts on import_batches
ALTER TABLE import_batches
    ADD COLUMN IF NOT EXISTS confirm_attempt_id UUID;

-- Backfill any pre-existing CONFIRMING rows if upgrading mid-flight
UPDATE import_batches
SET confirm_attempt_id = gen_random_uuid()
WHERE status = 'CONFIRMING' AND confirm_attempt_id IS NULL;

-- Expand batch status CHECK constraint to include PREVIEW_FAILED (R1-A)
ALTER TABLE import_batches
    DROP CONSTRAINT IF EXISTS ck_import_batches_status;
ALTER TABLE import_batches
    ADD CONSTRAINT ck_import_batches_status CHECK (
        status IN ('PREVIEWED', 'PREVIEW_FAILED', 'CONFIRMING', 'COMPLETED', 'FAILED', 'CANCELLED', 'EXPIRED')
    );

-- Enforce confirm lease + fencing token presence whenever CONFIRMING (R1-C)
ALTER TABLE import_batches
    DROP CONSTRAINT IF EXISTS ck_import_batches_confirm_lease_required;
ALTER TABLE import_batches
    ADD CONSTRAINT ck_import_batches_confirm_lease_required CHECK (
        (status <> 'CONFIRMING') OR (confirm_lease_expires_at IS NOT NULL AND confirm_attempt_id IS NOT NULL)
    );

-- Ensure PREVIEW_FAILED and terminal batches never allow can_confirm = TRUE (R1-A)
ALTER TABLE import_batches
    DROP CONSTRAINT IF EXISTS ck_import_batches_can_confirm_requires_previewed;
ALTER TABLE import_batches
    ADD CONSTRAINT ck_import_batches_can_confirm_requires_previewed CHECK (
        (can_confirm = FALSE) OR (status = 'PREVIEWED')
    );

CREATE INDEX IF NOT EXISTS idx_import_batches_expires_preview
    ON import_batches (expires_at)
    WHERE status IN ('PREVIEWED', 'PREVIEW_FAILED');

-- 2. Normalize any pre-existing import_batch_items before tightening R1-B constraints
UPDATE import_batch_items
SET action = 'ERROR',
    status = 'INVALID'
WHERE action = 'SKIP' OR status = 'ERROR';

UPDATE import_batch_items
SET status = 'VALID'
WHERE status = 'WARNING';

UPDATE import_batch_items
SET status = 'APPLIED'
WHERE status = 'IMPORTED';

-- Enforce strict separation between action (CREATE, UPDATE, ERROR) and status (VALID, INVALID, APPLIED, FAILED)
ALTER TABLE import_batch_items
    DROP CONSTRAINT IF EXISTS ck_import_batch_items_action;
ALTER TABLE import_batch_items
    ADD CONSTRAINT ck_import_batch_items_action CHECK (
        action IN ('CREATE', 'UPDATE', 'ERROR')
    );

ALTER TABLE import_batch_items
    DROP CONSTRAINT IF EXISTS ck_import_batch_items_status;
ALTER TABLE import_batch_items
    ADD CONSTRAINT ck_import_batch_items_status CHECK (
        status IN ('VALID', 'INVALID', 'APPLIED', 'FAILED')
    );

ALTER TABLE import_batch_items
    DROP CONSTRAINT IF EXISTS ck_import_batch_items_action_status_consistency;
ALTER TABLE import_batch_items
    ADD CONSTRAINT ck_import_batch_items_action_status_consistency CHECK (
        (action = 'ERROR' AND status IN ('INVALID', 'FAILED'))
        OR (action IN ('CREATE', 'UPDATE') AND status IN ('VALID', 'APPLIED', 'FAILED'))
    );

-- Replace partial unique index predicate to filter on action <> 'ERROR' instead of status (R1-B)
DROP INDEX IF EXISTS uq_import_batch_items_active_code;
CREATE UNIQUE INDEX uq_import_batch_items_active_code
    ON import_batch_items (batch_id, recipe_code)
    WHERE action <> 'ERROR' AND recipe_code IS NOT NULL;
