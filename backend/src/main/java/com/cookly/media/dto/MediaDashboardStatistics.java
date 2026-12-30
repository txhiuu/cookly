package com.cookly.media.dto;

/**
 * Aggregate media asset lifecycle metrics for Admin Dashboard analytics.
 */
public record MediaDashboardStatistics(
        long totalAssets,
        long uploadPending,
        long staged,
        long attached,
        long deletePending,
        long deleted,
        long deleteFailed
) {
}
