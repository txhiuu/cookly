package com.cookly.media.entity;

/**
 * Lifecycle state machine for durable coordination between Cloudinary and PostgreSQL ({@code media_assets}).
 */
public enum MediaAssetStatus {
    UPLOAD_PENDING,
    STAGED,
    ATTACHED,
    DELETE_PENDING,
    DELETED,
    DELETE_FAILED
}
