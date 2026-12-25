-- =============================================================================
-- V6: Media Assets Lifecycle & Outbox Schema (Cloudinary Server-Side Tracking)
-- Cookly - Batch 02 / WP07-B
-- =============================================================================

CREATE TABLE media_assets (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    public_id VARCHAR(255) NOT NULL,
    secure_url TEXT,
    asset_scope VARCHAR(30) NOT NULL,
    resource_type VARCHAR(20) NOT NULL DEFAULT 'image',
    format VARCHAR(20),
    width INTEGER,
    height INTEGER,
    bytes BIGINT,
    uploaded_by UUID NOT NULL,
    status VARCHAR(25) NOT NULL,
    upload_lease_expires_at TIMESTAMPTZ,
    staged_expires_at TIMESTAMPTZ,
    attached_at TIMESTAMPTZ,
    delete_attempts INTEGER NOT NULL DEFAULT 0,
    next_delete_attempt_at TIMESTAMPTZ,
    last_error TEXT,
    deleted_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_media_assets_public_id UNIQUE (public_id),
    CONSTRAINT fk_media_assets_uploaded_by FOREIGN KEY (uploaded_by) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT ck_media_assets_public_id_not_blank CHECK (LENGTH(TRIM(public_id)) > 0),
    CONSTRAINT ck_media_assets_scope CHECK (asset_scope IN ('RECIPE_IMAGE', 'CATEGORY_IMAGE', 'INGREDIENT_IMAGE')),
    CONSTRAINT ck_media_assets_resource_type CHECK (resource_type IN ('image')),
    CONSTRAINT ck_media_assets_status CHECK (
        status IN ('UPLOAD_PENDING', 'STAGED', 'ATTACHED', 'DELETE_PENDING', 'DELETED', 'DELETE_FAILED')
    ),
    CONSTRAINT ck_media_assets_secure_url_https CHECK (
        secure_url IS NULL OR (LENGTH(TRIM(secure_url)) > 0 AND LOWER(secure_url) LIKE 'https://%')
    ),
    CONSTRAINT ck_media_assets_format_not_blank CHECK (format IS NULL OR LENGTH(TRIM(format)) > 0),
    CONSTRAINT ck_media_assets_width_positive CHECK (width IS NULL OR width > 0),
    CONSTRAINT ck_media_assets_height_positive CHECK (height IS NULL OR height > 0),
    CONSTRAINT ck_media_assets_bytes_positive CHECK (bytes IS NULL OR bytes > 0),
    CONSTRAINT ck_media_assets_delete_attempts_non_neg CHECK (delete_attempts >= 0),
    CONSTRAINT ck_media_assets_upload_pending_lease CHECK (
        status <> 'UPLOAD_PENDING' OR upload_lease_expires_at IS NOT NULL
    ),
    CONSTRAINT ck_media_assets_staged_expiry CHECK (
        status <> 'STAGED' OR staged_expires_at IS NOT NULL
    ),
    CONSTRAINT ck_media_assets_staged_attached_metadata CHECK (
        status NOT IN ('STAGED', 'ATTACHED')
        OR (
            secure_url IS NOT NULL
            AND format IS NOT NULL
            AND width IS NOT NULL
            AND height IS NOT NULL
            AND bytes IS NOT NULL
        )
    )
);

CREATE INDEX idx_media_assets_upload_pending_lease
    ON media_assets (status, upload_lease_expires_at)
    WHERE status = 'UPLOAD_PENDING';

CREATE INDEX idx_media_assets_staged_expires
    ON media_assets (status, staged_expires_at)
    WHERE status = 'STAGED';

CREATE INDEX idx_media_assets_delete_pending_retry
    ON media_assets (status, next_delete_attempt_at)
    WHERE status = 'DELETE_PENDING';

CREATE INDEX idx_media_assets_uploaded_by_status
    ON media_assets (uploaded_by, status);
