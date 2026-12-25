package com.cookly.media.service;

/**
 * Summary of a single bounded media cleanup & reconciliation pass across
 * {@code UPLOAD_PENDING}, expired {@code STAGED}, and {@code DELETE_PENDING} queues.
 */
public record MediaCleanupCycleResult(
        boolean enabled,
        boolean uploadPendingLockAcquired,
        int uploadPendingProcessed,
        int uploadPendingDeleted,
        boolean stagedLockAcquired,
        int stagedTransitioned,
        int stagedImmediateDeleted,
        boolean deletePendingLockAcquired,
        int deletePendingProcessed,
        int deletePendingDeleted,
        int deletePendingFailed
) {

    public static MediaCleanupCycleResult disabled() {
        return new MediaCleanupCycleResult(false, false, 0, 0, false, 0, 0, false, 0, 0, 0);
    }
}
