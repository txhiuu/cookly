package com.cookly.interaction.service;

import com.cookly.common.event.CooklyNotificationEvent;
import com.cookly.common.event.NotificationEventType;
import com.cookly.common.event.NotificationReferenceType;
import com.cookly.common.exception.BadRequestException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import com.cookly.common.exception.ConflictException;
import com.cookly.common.exception.ForbiddenException;
import com.cookly.common.exception.ResourceNotFoundException;
import com.cookly.common.exception.UnprocessableEntityException;
import com.cookly.common.util.PaginationUtils;
import com.cookly.interaction.dto.CommentDeletionMode;
import com.cookly.interaction.dto.CommentDeletionResponse;
import com.cookly.interaction.dto.CreateRecipeCommentRequest;
import com.cookly.interaction.dto.RecipeCommentResponse;
import com.cookly.interaction.dto.UpdateRecipeCommentRequest;
import com.cookly.interaction.entity.Comment;
import com.cookly.interaction.entity.CommentLifecycleStatus;
import com.cookly.interaction.repository.CommentRepository;
import com.cookly.recipe.entity.Recipe;
import com.cookly.user.entity.User;
import com.cookly.user.mapper.UserMapper;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Transactional 2-level recipe comment service enforcing same-recipe hierarchy, depth limit,
 * author ownership, optimistic edit locking, and serialized root-placeholder integrity under {@code FOR UPDATE}.
 */
@Service
public class CommentServiceImpl implements CommentService {

    public static final int DEFAULT_PAGE_SIZE = 10;
    public static final int MAX_PAGE_SIZE = 30;
    private static final int MAX_CONTENT_LENGTH = 1000;
    private static final Sort DEFAULT_ROOT_SORT = Sort.by(
            Sort.Order.desc("createdAt"),
            Sort.Order.asc("id")
    );
    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of("createdAt", "id");

    private final CommentRepository commentRepository;
    private final InteractionTargetSupport targetSupport;
    private final UserMapper userMapper;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    public CommentServiceImpl(
            CommentRepository commentRepository,
            InteractionTargetSupport targetSupport,
            UserMapper userMapper,
            Clock clock
    ) {
        this(commentRepository, targetSupport, userMapper, null, clock);
    }

    @Autowired
    public CommentServiceImpl(
            CommentRepository commentRepository,
            InteractionTargetSupport targetSupport,
            UserMapper userMapper,
            ObjectProvider<ApplicationEventPublisher> eventPublisherProvider,
            Clock clock
    ) {
        this.commentRepository = commentRepository;
        this.targetSupport = targetSupport;
        this.userMapper = userMapper;
        this.eventPublisher = eventPublisherProvider != null ? eventPublisherProvider.getIfAvailable() : null;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public Page<RecipeCommentResponse> listRecipeComments(UUID recipeId, Pageable pageable) {
        targetSupport.requirePubliclyVisibleRecipe(recipeId);
        Pageable normalized = normalizeCommentPageable(pageable);

        Page<Comment> rootPage = commentRepository.findRootCommentsByRecipeId(recipeId, normalized);
        if (rootPage.isEmpty()) {
            return new PageImpl<>(List.of(), normalized, rootPage.getTotalElements());
        }

        List<Comment> roots = rootPage.getContent();
        List<UUID> rootIds = roots.stream().map(Comment::getId).toList();

        // Batch-fetch all level-1 replies in a single IN query to maintain O(1) query count.
        Map<UUID, List<RecipeCommentResponse>> repliesByParentId = new HashMap<>();
        for (Comment reply : commentRepository.findActiveRepliesByParentIdIn(rootIds)) {
            UUID parentId = reply.getParentId();
            if (parentId != null) {
                repliesByParentId.computeIfAbsent(parentId, ignored -> new ArrayList<>())
                        .add(toResponse(reply, List.of()));
            }
        }

        List<RecipeCommentResponse> items = roots.stream()
                .map(root -> toResponse(root, repliesByParentId.getOrDefault(root.getId(), List.of())))
                .toList();
        return new PageImpl<>(items, normalized, rootPage.getTotalElements());
    }

    @Override
    @Transactional
    public RecipeCommentResponse createComment(UUID recipeId, UUID currentUserId, CreateRecipeCommentRequest request) {
        if (request == null) {
            throw new BadRequestException("Comment request must not be null");
        }
        User author = targetSupport.requireActiveUser(currentUserId);
        String content = targetSupport.sanitizeRequiredPlainText(request.content(), "content", MAX_CONTENT_LENGTH);
        Recipe recipe = targetSupport.requirePublishedRecipeForInteraction(recipeId);

        Comment parent = null;
        if (request.parentId() != null) {
            // Lock the parent comment row FOR UPDATE to serialize reply creation against parent deletion.
            parent = commentRepository.findByIdForUpdate(request.parentId())
                    .orElseThrow(() -> new ResourceNotFoundException("COMMENT_NOT_FOUND", "Parent comment not found"));
            if (!recipeId.equals(parent.getRecipeId())) {
                throw new BadRequestException(
                        "COMMENT_PARENT_TARGET_MISMATCH",
                        "Parent comment belongs to a different recipe"
                );
            }
            if (parent.getParentId() != null) {
                throw new BadRequestException(
                        "COMMENT_MAX_DEPTH_EXCEEDED",
                        "Replies are restricted to 2 levels; replying to a reply is not allowed"
                );
            }
            if (!parent.isActive()) {
                throw new UnprocessableEntityException(
                        "COMMENT_PARENT_UNAVAILABLE",
                        "Parent comment is no longer active for replies"
                );
            }
        }

        Comment saved = commentRepository.saveAndFlush(new Comment(recipe, author, parent, content));
        if (eventPublisher != null) {
            String actorName = author.getFullName() != null && !author.getFullName().isBlank()
                    ? author.getFullName().trim()
                    : "Một đầu bếp";
            String recipeTitle = CooklyNotificationEvent.sanitizeSnippet(recipe.getTitle(), 120);
            String actionUrl = recipe.getSlug() != null ? "/recipes/" + recipe.getSlug() : null;
            UUID parentAuthorId = parent != null ? parent.getAuthorId() : null;
            if (parentAuthorId != null && !parentAuthorId.equals(currentUserId)) {
                String snippet = CooklyNotificationEvent.sanitizeSnippet(content, 160);
                eventPublisher.publishEvent(CooklyNotificationEvent.of(
                        parentAuthorId,
                        currentUserId,
                        NotificationEventType.COMMENT_REPLIED,
                        actorName + " đã trả lời bình luận của bạn",
                        snippet.isEmpty()
                                ? actorName + " đã trả lời bình luận của bạn tại \"" + recipeTitle + "\"."
                                : "\"" + snippet + "\"",
                        NotificationReferenceType.RECIPE,
                        recipe.getId(),
                        actionUrl,
                        "comment:reply:" + saved.getId() + ":" + parentAuthorId
                ));
            }
            UUID recipeAuthorId = recipe.getAuthor() != null ? recipe.getAuthor().getId() : null;
            if (recipeAuthorId != null
                    && !recipeAuthorId.equals(currentUserId)
                    && !recipeAuthorId.equals(parentAuthorId)) {
                eventPublisher.publishEvent(CooklyNotificationEvent.of(
                        recipeAuthorId,
                        currentUserId,
                        NotificationEventType.COMMENT_CREATED,
                        "Có bình luận mới trên công thức của bạn",
                        actorName + " đã bình luận về công thức \"" + recipeTitle + "\".",
                        NotificationReferenceType.RECIPE,
                        recipe.getId(),
                        actionUrl,
                        "comment:create:" + saved.getId() + ":" + recipeAuthorId
                ));
            }
        }
        return toResponse(saved, List.of());
    }

    @Override
    @Transactional
    public RecipeCommentResponse updateComment(UUID commentId, UUID currentUserId, UpdateRecipeCommentRequest request) {
        if (commentId == null) {
            throw new BadRequestException("Comment ID must not be null");
        }
        if (request == null) {
            throw new BadRequestException("Comment update request must not be null");
        }
        targetSupport.requireActiveUser(currentUserId);
        String content = targetSupport.sanitizeRequiredPlainText(request.content(), "content", MAX_CONTENT_LENGTH);

        Comment comment = commentRepository.findByIdForUpdate(commentId)
                .orElseThrow(() -> new ResourceNotFoundException("COMMENT_NOT_FOUND", "Comment not found"));
        if (comment.isDeleted()) {
            throw new ResourceNotFoundException("COMMENT_NOT_FOUND", "Comment not found");
        }
        if (!currentUserId.equals(comment.getAuthorId())) {
            throw new ForbiddenException("Only the comment author can edit this comment");
        }
        if (!comment.isActive()) {
            throw new UnprocessableEntityException(
                    "COMMENT_NOT_EDITABLE",
                    "Placeholder or moderated comments cannot be edited"
            );
        }
        if (request.version() == null || comment.getVersion() != request.version().longValue()) {
            throw new ConflictException(
                    "COMMENT_VERSION_CONFLICT",
                    "Comment was modified concurrently; refresh and retry with the latest version"
            );
        }

        comment.editContent(content, clock.instant());
        Comment saved = commentRepository.saveAndFlush(comment);
        return toResponse(saved, List.of());
    }

    @Override
    @Transactional
    public CommentDeletionResponse deleteComment(UUID commentId, UUID currentUserId) {
        if (commentId == null) {
            throw new BadRequestException("Comment ID must not be null");
        }
        targetSupport.requireActiveUser(currentUserId);

        Comment snapshot = commentRepository.findById(commentId)
                .orElseThrow(() -> new ResourceNotFoundException("COMMENT_NOT_FOUND", "Comment not found"));
        if (snapshot.isDeleted()) {
            throw new ResourceNotFoundException("COMMENT_NOT_FOUND", "Comment not found");
        }

        // Fixed top-down lock order (root parent -> reply) guarantees deadlock-free serialization
        // between concurrent root deletions, reply additions, and reply removals.
        UUID parentId = snapshot.getParentId();
        Comment lockedParent = parentId != null
                ? commentRepository.findByIdForUpdate(parentId).orElse(null)
                : null;
        Comment target = commentRepository.findByIdForUpdate(commentId)
                .orElseThrow(() -> new ResourceNotFoundException("COMMENT_NOT_FOUND", "Comment not found"));
        if (target.isDeleted()) {
            throw new ResourceNotFoundException("COMMENT_NOT_FOUND", "Comment not found");
        }
        if (!currentUserId.equals(target.getAuthorId())) {
            throw new ForbiddenException("Only the comment author can delete this comment");
        }
        if (!target.isActive()) {
            throw new UnprocessableEntityException(
                    "COMMENT_NOT_DELETABLE",
                    "Placeholder or moderated comments cannot be deleted"
            );
        }

        UUID targetRecipeId = target.getRecipeId();
        if (target.isRoot()) {
            boolean hasActiveReplies = commentRepository.existsByParent_IdAndDeletedAtIsNullAndLifecycleStatus(
                    target.getId(),
                    CommentLifecycleStatus.ACTIVE
            );
            if (hasActiveReplies) {
                target.markDeletedPlaceholder();
                commentRepository.saveAndFlush(target);
                return new CommentDeletionResponse(
                        target.getId(),
                        targetRecipeId,
                        CommentLifecycleStatus.DELETED_PLACEHOLDER,
                        CommentDeletionMode.PLACEHOLDER,
                        true
                );
            }
            target.markSoftDeleted(clock.instant());
            commentRepository.saveAndFlush(target);
            return new CommentDeletionResponse(
                    target.getId(),
                    targetRecipeId,
                    CommentLifecycleStatus.DELETED,
                    CommentDeletionMode.REMOVED,
                    false
            );
        }

        target.markSoftDeleted(clock.instant());
        commentRepository.saveAndFlush(target);

        if (lockedParent != null
                && lockedParent.getLifecycleStatus() == CommentLifecycleStatus.DELETED_PLACEHOLDER
                && !commentRepository.existsByParent_IdAndDeletedAtIsNullAndLifecycleStatus(
                        lockedParent.getId(),
                        CommentLifecycleStatus.ACTIVE
                )) {
            lockedParent.markSoftDeleted(clock.instant());
            commentRepository.saveAndFlush(lockedParent);
        }

        return new CommentDeletionResponse(
                target.getId(),
                targetRecipeId,
                CommentLifecycleStatus.DELETED,
                CommentDeletionMode.REMOVED,
                false
        );
    }

    private RecipeCommentResponse toResponse(Comment comment, List<RecipeCommentResponse> replies) {
        boolean placeholder = comment.isPlaceholder();
        return new RecipeCommentResponse(
                comment.getId(),
                comment.getRecipeId(),
                comment.getParentId(),
                placeholder || comment.getAuthor() == null ? null : userMapper.toSummaryResponse(comment.getAuthor()),
                placeholder ? null : comment.getContent(),
                comment.getLifecycleStatus(),
                placeholder,
                comment.getEditedAt(),
                comment.getVersion(),
                comment.getCreatedAt(),
                comment.getUpdatedAt(),
                replies == null ? List.of() : List.copyOf(replies)
        );
    }

    private Pageable normalizeCommentPageable(Pageable pageable) {
        if (pageable == null || pageable.isUnpaged()) {
            return PageRequest.of(0, DEFAULT_PAGE_SIZE, DEFAULT_ROOT_SORT);
        }
        Pageable normalized = PaginationUtils.normalizePageable(pageable, DEFAULT_ROOT_SORT, ALLOWED_SORT_FIELDS, "comment");
        int clampedSize = Math.min(normalized.getPageSize(), MAX_PAGE_SIZE);
        Sort sort = targetSupport.withDeterministicIdTieBreaker(normalized.getSort());
        return PageRequest.of(normalized.getPageNumber(), clampedSize, sort);
    }
}
