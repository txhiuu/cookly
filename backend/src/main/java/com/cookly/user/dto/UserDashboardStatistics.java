package com.cookly.user.dto;

/**
 * Aggregate user metrics for Admin Dashboard analytics.
 */
public record UserDashboardStatistics(
        long totalUsers,
        long activeUsers,
        long lockedUsers,
        long disabledUsers,
        long emailVerifiedUsers,
        long activeAdmins
) {
}
