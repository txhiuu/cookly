package com.cookly.category.dto;

import java.util.UUID;

/**
 * Public and nested recipe-summary representation of an active dish category.
 */
public record CategorySummaryResponse(
        UUID id,
        String code,
        String name,
        String slug,
        String description,
        String imageUrl,
        int sortOrder
) {
}
