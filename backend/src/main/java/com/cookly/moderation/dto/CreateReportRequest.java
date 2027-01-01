package com.cookly.moderation.dto;

import com.cookly.moderation.entity.ReportReasonType;
import com.cookly.moderation.entity.ReportTargetType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/**
 * Request payload to file a content moderation report against a publicly visible resource.
 */
public record CreateReportRequest(
        @Schema(description = "Reported domain resource type", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "targetType is required")
        ReportTargetType targetType,

        @Schema(description = "UUID of the reported resource", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "targetId is required")
        UUID targetId,

        @Schema(description = "Standardized violation category", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "reasonType is required")
        ReportReasonType reasonType,

        @Schema(description = "Optional plain-text explanation provided by the reporter", maxLength = 1000)
        @Size(max = 1000, message = "reasonDetail must not exceed 1000 characters")
        String reasonDetail
) {
}
