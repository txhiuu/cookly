package com.cookly.community.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Optimistically versioned request payload to edit an existing Community Showcase post.
 */
public record UpdateCommunityPostRequest(
        @Schema(description = "Optional showcase headline", maxLength = 200)
        @Size(max = 200, message = "title must not exceed 200 characters")
        String title,

        @Schema(description = "Updated showcase caption / cooking story", requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 5000)
        @NotBlank(message = "content must not be blank")
        @Size(max = 5000, message = "content must not exceed 5000 characters")
        String content,

        @Schema(description = "Replacement image attachments (0..4 items). Removed images are scheduled for media release.")
        @Size(max = 4, message = "A community post may contain at most 4 images")
        @Valid
        List<CommunityImageRequest> images,

        @Schema(description = "Expected optimistic lock version of the community post", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "version is required")
        Long version
) {
}
