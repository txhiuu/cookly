package com.cookly.community.service;

import com.cookly.user.entity.User;

import java.util.UUID;

/**
 * Coordinated moderation service for hiding community showcase posts and comments under DB row locks.
 */
public interface CommunityModerationService {

    /**
     * Transitions an active community post to {@code HIDDEN_BY_MODERATION}, retaining images
     * and returning a pre-moderation snapshot for restricted admin audit preservation.
     */
    String hidePostByModerationLocked(UUID postId, User admin, String reason);

    /**
     * Transitions an active community comment to {@code HIDDEN_BY_MODERATION}, masking public text
     * while returning pre-redaction text for restricted admin audit preservation and collapsing any
     * empty {@code DELETED_PLACEHOLDER} parent cleanly.
     */
    String hideCommentByModerationLocked(UUID commentId, User admin, String reason);

    static String formatPostSnapshot(String recipeTitleSnapshot, String postTitle, String content) {
        StringBuilder sb = new StringBuilder();
        if (recipeTitleSnapshot != null && !recipeTitleSnapshot.isBlank()) {
            sb.append("[Recipe: ").append(recipeTitleSnapshot.trim()).append("] ");
        }
        if (postTitle != null && !postTitle.isBlank()) {
            sb.append(postTitle.trim()).append(" — ");
        }
        if (content != null) {
            sb.append(content.trim());
        }
        return sb.toString().trim();
    }
}
