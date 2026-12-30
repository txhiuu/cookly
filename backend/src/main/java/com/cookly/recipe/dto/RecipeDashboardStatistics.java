package com.cookly.recipe.dto;

/**
 * Read-only aggregate recipe counts for Admin Dashboard orchestration.
 */
public record RecipeDashboardStatistics(
        long draftCount,
        long pendingReviewCount,
        long publishedCount,
        long rejectedCount,
        long archivedCount,
        long deletedCount,
        long manualCount,
        long importCount,
        long userSubmissionCount
) {
}
