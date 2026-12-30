package com.cookly.recipeimport.model;

import java.util.UUID;

/**
 * Durable record of a media asset staged via {@link com.cookly.media.service.MediaService}
 * during Phase 2 Confirm prior to committing the relational recipe transaction, fenced to {@code attemptId}.
 */
public record UploadedImportMediaRecord(
        UUID attemptId,
        String normalizedZipPath,
        UUID assetId,
        String publicId,
        String secureUrl,
        boolean createdInBatch
) {
    public boolean belongsToAttempt(UUID targetAttemptId) {
        return targetAttemptId != null && targetAttemptId.equals(attemptId);
    }
}
