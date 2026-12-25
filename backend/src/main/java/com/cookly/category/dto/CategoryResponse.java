package com.cookly.category.dto;

import java.time.Instant;
import java.util.UUID;

/**
 * Detailed category representation for administrative views; excludes internal soft-delete timestamps.
 */
public record CategoryResponse(
        UUID id,
        String code,
        String name,
        String slug,
        String description,
        String imageUrl,
        String imagePublicId,
        int sortOrder,
        boolean active,
        Instant createdAt,
        Instant updatedAt
) {
}
