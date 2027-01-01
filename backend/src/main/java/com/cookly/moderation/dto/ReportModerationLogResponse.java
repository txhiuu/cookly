package com.cookly.moderation.dto;

import com.cookly.moderation.entity.ReportModerationAction;
import com.cookly.moderation.entity.ReportStatus;
import com.cookly.user.dto.UserSummaryResponse;

import java.time.Instant;
import java.util.UUID;

/**
 * Immutable moderation action history entry recorded in {@code report_moderation_logs}.
 */
public record ReportModerationLogResponse(
        UUID id,
        UUID moderationReportId,
        UserSummaryResponse actor,
        ReportModerationAction action,
        ReportStatus fromStatus,
        ReportStatus toStatus,
        String note,
        String targetSnapshotAtAction,
        Instant createdAt
) {
}
