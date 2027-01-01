package com.cookly.moderation.dto;

import com.cookly.moderation.entity.ReportReasonType;
import com.cookly.moderation.entity.ReportStatus;
import com.cookly.moderation.entity.ReportTargetType;

import java.time.Instant;
import java.util.UUID;

/**
 * Reporter confirmation response returned after filing a report without disclosing moderation internals.
 */
public record ReportReceiptResponse(
        UUID id,
        ReportTargetType targetType,
        UUID targetId,
        ReportReasonType reasonType,
        ReportStatus status,
        Instant createdAt
) {
}
