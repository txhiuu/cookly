package com.cookly.community.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/**
 * Request payload to create a level-0 root comment or level-1 reply on a community showcase post.
 */
public record CreateCommunityCommentRequest(
        @Schema(description = "Plain-text comment body", requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 2000)
        @NotBlank(message = "content must not be blank")
        @Size(max = 2000, message = "content must not exceed 2000 characters")
        String content,

        @Schema(description = "Optional parent root comment UUID on the same post for level-1 reply creation")
        UUID parentId
) {
}
