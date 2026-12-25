package com.cookly.media.dto;

import com.cookly.media.entity.MediaAssetScope;
import com.cookly.media.entity.MediaAssetStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

/**
 * Safe API representation of a staged media asset uploaded via {@code POST /api/v1/media/images}.
 * Never exposes provider credentials, signatures, or raw provider maps.
 */
@Schema(description = "Uploaded staged media asset metadata")
public record MediaUploadResponse(
        @Schema(description = "Media asset UUID", example = "9e7b1112-8b9f-4c2f-b922-9f4e2a1f4b01")
        UUID assetId,
        @Schema(description = "Server-generated Cloudinary public_id", example = "cookly/dev/recipes/2026/12/c0c1f508-1834-43c1-90aa-1f0d933bb821")
        String publicId,
        @Schema(description = "HTTPS delivery URL returned by storage provider", example = "https://res.cloudinary.com/demo/image/upload/v1/cookly/dev/recipes/2026/12/c0c1f508.jpg")
        String imageUrl,
        @Schema(description = "Normalized raster image format", example = "jpg")
        String format,
        @Schema(description = "Validated pixel width", example = "1280")
        int width,
        @Schema(description = "Validated pixel height", example = "720")
        int height,
        @Schema(description = "Validated stored file size in bytes", example = "248912")
        long bytes,
        @Schema(description = "Immutable upload domain scope", example = "RECIPE_IMAGE")
        MediaAssetScope scope,
        @Schema(description = "Current asset lifecycle state", example = "STAGED")
        MediaAssetStatus status,
        @Schema(description = "Staging expiration timestamp in UTC")
        Instant stagedExpiresAt
) {
}
