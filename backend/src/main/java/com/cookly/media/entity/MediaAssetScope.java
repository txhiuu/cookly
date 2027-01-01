package com.cookly.media.entity;

/**
 * Permitted domain scopes for tracked media assets in WP07.
 * Prevents assets uploaded for one purpose from being claimed across incompatible entities.
 */
public enum MediaAssetScope {
    RECIPE_IMAGE,
    CATEGORY_IMAGE,
    INGREDIENT_IMAGE,
    COMMUNITY_POST_IMAGE
}
