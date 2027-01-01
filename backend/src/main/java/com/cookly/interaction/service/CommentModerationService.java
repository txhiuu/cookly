package com.cookly.interaction.service;

import com.cookly.user.entity.User;

import java.util.UUID;

/**
 * Transactional comment moderation service invoked during report resolution ({@code HIDE_TARGET}).
 */
public interface CommentModerationService {

    /**
     * Hides an active recipe comment using fixed parent-first lock order and collapses any
     * parent {@code DELETED_PLACEHOLDER} that loses its last remaining active reply.
     *
     * @return pre-redaction comment text for restricted admin audit preservation
     */
    String hideCommentByModerationLocked(UUID commentId, User admin, String reason);
}
