package com.cookly.moderation.dto;

import com.cookly.moderation.entity.ReportModerationAction;
import com.cookly.moderation.entity.ReportReasonType;
import com.cookly.moderation.entity.ReportStatus;
import com.cookly.moderation.entity.ReportTargetType;
import com.cookly.user.dto.UserSummaryResponse;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Full administrative report detail preserving report-time evidence snapshot, live target state,
 * optional review ETag reference, and immutable audit history. Paired with strong HTTP {@code ETag}.
 */
public record AdminModerationReportDetailResponse(
        UUID id,
        ReportTargetType targetType,
        UUID targetId,
        UserSummaryResponse reporter,
        UserSummaryResponse targetAuthor,
        String targetContentSnapshot,
        String currentTargetState,
        String currentTargetContent,
        String targetReviewEtag,
        ReportReasonType reasonType,
        String reasonDetail,
        ReportStatus status,
        ReportModerationAction resolutionAction,
        String resolutionNote,
        UserSummaryResponse resolvedBy,
        Instant resolvedAt,
        long version,
        Instant createdAt,
        Instant updatedAt,
        List<ReportModerationLogResponse> logs
) {
}
