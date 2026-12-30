-- =============================================================================
-- V9: Recipe Bulk Import Schema (Batch 04 - WP04-C)
-- Cookly - Batch 04 / WP04-C
-- =============================================================================

CREATE TABLE import_batches (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    uploaded_by UUID NOT NULL,
    confirmed_by UUID,
    original_filename VARCHAR(255) NOT NULL,
    archive_sha256 VARCHAR(64) NOT NULL,
    archive_size_bytes BIGINT NOT NULL,
    staging_archive_key VARCHAR(255),
    status VARCHAR(25) NOT NULL,
    total_recipes INTEGER NOT NULL DEFAULT 0,
    valid_count INTEGER NOT NULL DEFAULT 0,
    warning_count INTEGER NOT NULL DEFAULT 0,
    error_count INTEGER NOT NULL DEFAULT 0,
    can_confirm BOOLEAN NOT NULL DEFAULT FALSE,
    confirm_lease_expires_at TIMESTAMPTZ,
    expires_at TIMESTAMPTZ NOT NULL,
    confirmed_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    cancelled_at TIMESTAMPTZ,
    errors_json JSONB,
    result_json JSONB,
    failure_reason VARCHAR(500),
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_import_batches_uploaded_by FOREIGN KEY (uploaded_by) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT fk_import_batches_confirmed_by FOREIGN KEY (confirmed_by) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT ck_import_batches_original_filename_not_blank CHECK (LENGTH(TRIM(original_filename)) > 0),
    CONSTRAINT ck_import_batches_archive_sha256_hex CHECK (archive_sha256 ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ck_import_batches_archive_size_positive CHECK (archive_size_bytes > 0),
    CONSTRAINT ck_import_batches_status CHECK (
        status IN ('PREVIEWED', 'CONFIRMING', 'COMPLETED', 'FAILED', 'CANCELLED', 'EXPIRED')
    ),
    CONSTRAINT ck_import_batches_counts_non_neg CHECK (
        total_recipes >= 0 AND valid_count >= 0 AND warning_count >= 0 AND error_count >= 0
    ),
    CONSTRAINT ck_import_batches_can_confirm_requires_zero_errors CHECK (
        (can_confirm = FALSE) OR (error_count = 0 AND total_recipes > 0)
    ),
    CONSTRAINT ck_import_batches_confirm_lease_required CHECK (
        (status <> 'CONFIRMING') OR (confirm_lease_expires_at IS NOT NULL)
    ),
    CONSTRAINT ck_import_batches_preview_archive_required CHECK (
        (status <> 'PREVIEWED') OR (staging_archive_key IS NOT NULL)
    ),
    CONSTRAINT ck_import_batches_version_non_neg CHECK (version >= 0)
);

CREATE INDEX idx_import_batches_status_created
    ON import_batches (status, created_at DESC, id ASC);

CREATE INDEX idx_import_batches_uploaded_by_created
    ON import_batches (uploaded_by, created_at DESC, id ASC);

CREATE INDEX idx_import_batches_expires_active
    ON import_batches (expires_at)
    WHERE staging_archive_key IS NOT NULL;

CREATE INDEX idx_import_batches_confirming_lease
    ON import_batches (confirm_lease_expires_at)
    WHERE status = 'CONFIRMING';

CREATE TABLE import_batch_items (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    batch_id UUID NOT NULL,
    row_number INTEGER NOT NULL,
    recipe_code VARCHAR(64),
    title VARCHAR(200),
    action VARCHAR(20) NOT NULL,
    status VARCHAR(20) NOT NULL,
    target_recipe_id UUID,
    target_recipe_version BIGINT,
    target_status VARCHAR(25),
    normalized_payload_json JSONB,
    uploaded_media_json JSONB,
    errors_json JSONB,
    warnings_json JSONB,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_import_batch_items_batch FOREIGN KEY (batch_id) REFERENCES import_batches (id) ON DELETE CASCADE,
    CONSTRAINT fk_import_batch_items_target_recipe FOREIGN KEY (target_recipe_id) REFERENCES recipes (id) ON DELETE SET NULL,
    CONSTRAINT uq_import_batch_items_batch_row UNIQUE (batch_id, row_number),
    CONSTRAINT ck_import_batch_items_row_number CHECK (row_number >= 2),
    CONSTRAINT ck_import_batch_items_recipe_code_not_blank CHECK (
        recipe_code IS NULL OR LENGTH(TRIM(recipe_code)) > 0
    ),
    CONSTRAINT ck_import_batch_items_action CHECK (action IN ('CREATE', 'UPDATE', 'SKIP')),
    CONSTRAINT ck_import_batch_items_status CHECK (status IN ('VALID', 'WARNING', 'ERROR', 'IMPORTED', 'FAILED')),
    CONSTRAINT ck_import_batch_items_target_status CHECK (
        target_status IS NULL OR target_status IN ('DRAFT', 'PENDING_REVIEW')
    ),
    CONSTRAINT ck_import_batch_items_target_version_non_neg CHECK (
        target_recipe_version IS NULL OR target_recipe_version >= 0
    )
);

CREATE UNIQUE INDEX uq_import_batch_items_active_code
    ON import_batch_items (batch_id, recipe_code)
    WHERE status <> 'ERROR' AND recipe_code IS NOT NULL;

CREATE INDEX idx_import_batch_items_batch_row
    ON import_batch_items (batch_id, row_number ASC, id ASC);

CREATE INDEX idx_import_batch_items_batch_code
    ON import_batch_items (batch_id, recipe_code)
    WHERE recipe_code IS NOT NULL;

CREATE INDEX idx_import_batch_items_batch_status
    ON import_batch_items (batch_id, status);

CREATE INDEX idx_import_batch_items_target_recipe
    ON import_batch_items (target_recipe_id)
    WHERE target_recipe_id IS NOT NULL;
