package com.cookly.category.dto;

/**
 * Aggregate category metrics for Admin Dashboard analytics.
 */
public record CategoryDashboardStatistics(
        long totalCategories,
        long activeCategories,
        long inactiveCategories
) {
}
