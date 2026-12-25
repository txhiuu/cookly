package com.cookly.media.service;

/**
 * Resolved {@code (publicId, imageUrl)} pair produced when creating or updating Category or Ingredient images.
 */
public record ResolvedCatalogImage(
        String publicId,
        String imageUrl
) {
}
