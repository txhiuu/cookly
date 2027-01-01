package com.cookly.community.dto;

import java.util.UUID;

/**
 * Read representation of an image attached to a community showcase post.
 */
public record CommunityPostImageResponse(
        UUID id,
        String imageUrl,
        String cloudinaryPublicId,
        int displayOrder
) {
}
