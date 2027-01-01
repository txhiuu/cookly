package com.cookly.community.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Image reference payload attached to a community showcase post.
 * {@code cloudinaryPublicId} is verified against staged/attached {@code COMMUNITY_POST_IMAGE} assets.
 */
public record CommunityImageRequest(
        @Schema(description = "Cloudinary publicId returned from POST /api/v1/media/images?scope=COMMUNITY_POST_IMAGE", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "publicId must not be blank")
        @Size(max = 255, message = "publicId must not exceed 255 characters")
        String publicId,

        @Schema(description = "Optional image URL fallback used only when strict asset verification is disabled in dev/test")
        @Size(max = 500, message = "imageUrl must not exceed 500 characters")
        String imageUrl,

        @Schema(description = "Zero-based image display order (0..3)")
        @Min(value = 0, message = "displayOrder must be >= 0")
        Integer displayOrder
) {
}
