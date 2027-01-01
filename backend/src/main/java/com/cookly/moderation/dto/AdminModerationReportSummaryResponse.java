package com.cookly.moderation.dto;

import com.cookly.moderation.entity.ReportModerationAction;
import com.cookly.moderation.entity.ReportReasonType;
import com.cookly.moderation.entity.ReportStatus;
import com.cookly.moderation.entity.ReportTargetType;
import com.cookly.user.dto.UserSummaryResponse;

import java.time.Instant;
import java.util.UUID;

/**
 * Queue summary view of a user report for Administrative moderation triage.
 */
public record AdminModerationReportSummaryResponse(
        UUID id,
        ReportTargetType targetType,
        UUID targetId,
        UserSummaryResponse reporter,
        UserSummaryResponse targetAuthor,
        String targetContentSnapshot,
        ReportReasonType reasonType,
        String reasonDetail,
        ReportStatus status,
        ReportModerationAction resolutionAction,
        String resolutionNote,
        UserSummaryResponse resolvedBy,
        Instant resolvedAt,
        long version,
        Instant createdAt,
        Instant updatedAt
) {
}
