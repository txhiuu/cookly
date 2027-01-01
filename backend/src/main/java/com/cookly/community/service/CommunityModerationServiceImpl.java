package com.cookly.community.service;

import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.ResourceNotFoundException;
import com.cookly.common.exception.UnprocessableEntityException;
import com.cookly.community.entity.CommunityPost;
import com.cookly.community.entity.CommunityPostComment;
import com.cookly.community.repository.CommunityPostCommentRepository;
import com.cookly.community.repository.CommunityPostRepository;
import com.cookly.interaction.entity.CommentLifecycleStatus;
import com.cookly.user.entity.User;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Coordinates row-locked Admin moderation transitions on {@code community_posts}
 * and 2-level {@code community_post_comments}.
 */
@Service
public class CommunityModerationServiceImpl implements CommunityModerationService {

    private final CommunityPostRepository postRepository;
    private final CommunityPostCommentRepository commentRepository;
    private final Clock clock;

    public CommunityModerationServiceImpl(
            CommunityPostRepository postRepository,
            CommunityPostCommentRepository commentRepository,
            Clock clock
    ) {
        this.postRepository = postRepository;
        this.commentRepository = commentRepository;
        this.clock = clock;
    }

    @Override
    @Transactional
    public String hidePostByModerationLocked(UUID postId, User admin, String reason) {
        if (postId == null) {
            throw new BadRequestException("Post ID must not be null");
        }
        Objects.requireNonNull(admin, "admin must not be null");

        CommunityPost post = postRepository.findByIdForUpdate(postId)
                .orElseThrow(() -> new ResourceNotFoundException("COMMUNITY_POST_NOT_FOUND", "Community post not found"));
        if (post.isDeleted()) {
            throw new UnprocessableEntityException(
                    "TARGET_UNAVAILABLE_FOR_MODERATION",
                    "Target community post was deleted by its author"
            );
        }
        if (post.isHiddenByModeration()) {
            throw new UnprocessableEntityException(
                    "TARGET_ALREADY_MODERATED",
                    "Target community post is already hidden by moderation"
            );
        }

        String preModerationSnapshot = CommunityModerationService.formatPostSnapshot(
                post.getRecipeTitleSnapshot(),
                post.getTitle(),
                post.getContent()
        );
        post.hideByModeration(admin, reason, clock.instant());
        postRepository.saveAndFlush(post);
        return preModerationSnapshot;
    }

    @Override
    @Transactional
    public String hideCommentByModerationLocked(UUID commentId, User admin, String reason) {
        if (commentId == null) {
            throw new BadRequestException("Comment ID must not be null");
        }
        Objects.requireNonNull(admin, "admin must not be null");

        CommunityPostComment snapshot = commentRepository.findById(commentId)
                .orElseThrow(() -> new ResourceNotFoundException("COMMENT_NOT_FOUND", "Community comment not found"));

        UUID parentId = snapshot.getParentId();
        CommunityPostComment lockedParent = parentId != null
                ? commentRepository.findByIdForUpdate(parentId).orElse(null)
                : null;
        CommunityPostComment target = commentRepository.findByIdForUpdate(commentId)
                .orElseThrow(() -> new ResourceNotFoundException("COMMENT_NOT_FOUND", "Community comment not found"));

        if (target.isDeleted()) {
            throw new UnprocessableEntityException(
                    "TARGET_UNAVAILABLE_FOR_MODERATION",
                    "Target community comment was deleted by its author"
            );
        }
        if (target.getLifecycleStatus() == CommentLifecycleStatus.HIDDEN_BY_MODERATION) {
            throw new UnprocessableEntityException(
                    "TARGET_ALREADY_MODERATED",
                    "Target community comment is already hidden by moderation"
            );
        }
        if (!target.isActive()) {
            throw new UnprocessableEntityException(
                    "TARGET_UNAVAILABLE_FOR_MODERATION",
                    "Target community comment is a deleted placeholder and cannot be hidden"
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
