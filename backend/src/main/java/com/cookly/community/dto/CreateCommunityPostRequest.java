package com.cookly.community.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

/**
 * Request payload to publish a recipe-linked Community Showcase post.
 */
public record CreateCommunityPostRequest(
        @Schema(description = "UUID of the published recipe demonstrated by this showcase post", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotNull(message = "recipeId is required")
        UUID recipeId,

        @Schema(description = "Optional showcase headline", maxLength = 200)
        @Size(max = 200, message = "title must not exceed 200 characters")
        String title,

        @Schema(description = "Showcase caption / cooking story", requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 5000)
        @NotBlank(message = "content must not be blank")
        @Size(max = 5000, message = "content must not exceed 5000 characters")
        String content,

        @Schema(description = "Optional list of up to 4 staged COMMUNITY_POST_IMAGE attachments")
        @Size(max = 4, message = "A community post may contain at most 4 images")
        @Valid
        List<CommunityImageRequest> images
) {
}
