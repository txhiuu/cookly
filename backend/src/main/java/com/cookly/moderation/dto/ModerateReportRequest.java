package com.cookly.moderation.dto;

import com.cookly.moderation.entity.ReportModerationAction;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Administrative decision payload submitted with strong HTTP {@code If-Match} ETag.
 */
public record ModerateReportRequest(
        @Schema(description = "Moderation action (`START_REVIEW`, `HIDE_TARGET`, `ARCHIVE_RECIPE`, or `DISMISS`)", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "action is required")
        ReportModerationAction action,

        @Schema(description = "Optional plain-text moderation note or dismissal explanation", maxLength = 1000)
        @Size(max = 1000, message = "note must not exceed 1000 characters")
        String note
) {
}
