package com.cookly.media.service;

import com.cookly.media.dto.MediaUploadResponse;
import com.cookly.media.entity.MediaAssetScope;
import org.springframework.web.multipart.MultipartFile;

import java.util.UUID;

/**
 * Application service coordinating validated image uploads, durable {@code UPLOAD_PENDING} -> {@code STAGED}
 * transitions, and safe staged asset deletion outside open database transactions.
 */
public interface MediaService {

    /**
     * Validates a multipart upload, reserves a server-controlled {@code UPLOAD_PENDING} slot in PostgreSQL,
     * uploads to the configured storage provider outside any DB transaction, and marks the asset {@code STAGED}.
     */
    MediaUploadResponse uploadStaged(
            UUID actorId,
            boolean isAdmin,
            MediaAssetScope scope,
            MultipartFile file
    );

    /**
     * Validates raw image bytes for programmatic/internal upload callers (e.g., Batch 04 ZIP import)
     * through the same authorization, validation, and durable upload pipeline.
     */
    MediaUploadResponse uploadStagedBytes(
            UUID actorId,
            MediaAssetScope scope,
            byte[] bytes,
            String originalFilename
    );

    /**
     * Discards a {@code STAGED} asset owned by the caller (or any {@code STAGED} asset for {@code ADMIN})
     * by committing {@code DELETE_PENDING} first, invoking external destroy outside transactions, and marking
     * {@code DELETED} only upon confirmed provider completion ({@code ok} or idempotent {@code not found}).
     */
    void discardStagedAsset(UUID actorId, boolean isAdmin, UUID assetId);
}
