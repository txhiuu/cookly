package com.cookly.community.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Request payload to edit an active community showcase comment.
 */
public record UpdateCommunityCommentRequest(
        @Schema(description = "Updated plain-text comment body", requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 2000)
        @NotBlank(message = "content must not be blank")
        @Size(max = 2000, message = "content must not exceed 2000 characters")
        String content,

        @Schema(description = "Expected optimistic lock version of the comment", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "version is required")
        Long version
) {
}
