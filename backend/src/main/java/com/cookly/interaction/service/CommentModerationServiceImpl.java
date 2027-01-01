package com.cookly.interaction.service;

import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.ResourceNotFoundException;
import com.cookly.common.exception.UnprocessableEntityException;
import com.cookly.interaction.entity.Comment;
import com.cookly.interaction.entity.CommentLifecycleStatus;
import com.cookly.interaction.repository.CommentRepository;
import com.cookly.user.entity.User;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Coordinates deadlock-safe {@code FOR UPDATE} locking and moderation hiding of recipe comments.
 */
@Service
public class CommentModerationServiceImpl implements CommentModerationService {

    private final CommentRepository commentRepository;
    private final Clock clock;

    public CommentModerationServiceImpl(CommentRepository commentRepository, Clock clock) {
        this.commentRepository = commentRepository;
        this.clock = clock;
    }

    @Override
    @Transactional
    public String hideCommentByModerationLocked(UUID commentId, User admin, String reason) {
        if (commentId == null) {
            throw new BadRequestException("Comment ID must not be null");
        }
        Objects.requireNonNull(admin, "admin must not be null");

        Comment snapshot = commentRepository.findById(commentId)
                .orElseThrow(() -> new ResourceNotFoundException("COMMENT_NOT_FOUND", "Comment not found"));

        // Match CommentServiceImpl top-down lock order (root parent -> reply) to avoid deadlocks.
        UUID parentId = snapshot.getParentId();
        Comment lockedParent = parentId != null
                ? commentRepository.findByIdForUpdate(parentId).orElse(null)
                : null;
        Comment target = commentRepository.findByIdForUpdate(commentId)
                .orElseThrow(() -> new ResourceNotFoundException("COMMENT_NOT_FOUND", "Comment not found"));

        if (target.isDeleted()) {
            throw new UnprocessableEntityException(
                    "TARGET_UNAVAILABLE_FOR_MODERATION",
                    "Target comment was deleted by its author"
            );
        }
        if (target.getLifecycleStatus() == CommentLifecycleStatus.HIDDEN_BY_MODERATION) {
            throw new UnprocessableEntityException(
                    "TARGET_ALREADY_MODERATED",
                    "Target comment is already hidden by moderation"
            );
        }
        if (!target.isActive()) {
            throw new UnprocessableEntityException(
                    "TARGET_UNAVAILABLE_FOR_MODERATION",
                    "Target comment is a deleted placeholder and cannot be hidden"
            );
        }

        String preModerationContent = target.getContent();
        Instant now = clock.instant();
        target.hideByModeration(admin, reason, now);
        commentRepository.saveAndFlush(target);

        if (lockedParent != null
                && lockedParent.getLifecycleStatus() == CommentLifecycleStatus.DELETED_PLACEHOLDER
                && !commentRepository.existsByParent_IdAndDeletedAtIsNullAndLifecycleStatus(
                        lockedParent.getId(),
                        CommentLifecycleStatus.ACTIVE
                )) {
            lockedParent.markSoftDeleted(now);
            commentRepository.saveAndFlush(lockedParent);
        }

        return preModerationContent;
    }
}
