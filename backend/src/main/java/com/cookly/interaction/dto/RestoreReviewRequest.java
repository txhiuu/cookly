package com.cookly.interaction.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

/**
 * Optional reason payload supplied when an Admin restores a moderation-hidden review.
 */
public record RestoreReviewRequest(
        @Schema(description = "Optional moderation audit reason explaining why the review was restored", maxLength = 1000)
        @Size(max = 1000, message = "reason must not exceed 1000 characters")
        String reason
) {
}
