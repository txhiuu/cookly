package com.cookly.community.entity;

/**
 * Lifecycle & moderation status persisted for recipe-linked {@code community_posts} (V15).
 */
public enum CommunityPostStatus {
    ACTIVE,
    HIDDEN_BY_MODERATION,
    DELETED
}
