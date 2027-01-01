package com.cookly.community.service;

import com.cookly.common.event.CooklyNotificationEvent;
import com.cookly.common.event.NotificationEventType;
import com.cookly.common.event.NotificationReferenceType;
import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.ConflictException;
import com.cookly.common.exception.ForbiddenException;
import com.cookly.common.exception.ResourceNotFoundException;
import com.cookly.common.exception.UnprocessableEntityException;
import com.cookly.common.util.NormalizationUtils;
import com.cookly.common.util.PaginationUtils;
import com.cookly.community.dto.CommunityCommentDeletionResponse;
import com.cookly.community.dto.CommunityCommentResponse;
import com.cookly.community.dto.CommunityImageRequest;
import com.cookly.community.dto.CommunityPostImageResponse;
import com.cookly.community.dto.CommunityPostResponse;
import com.cookly.community.dto.CreateCommunityCommentRequest;
import com.cookly.community.dto.CreateCommunityPostRequest;
import com.cookly.community.dto.UpdateCommunityCommentRequest;
import com.cookly.community.dto.UpdateCommunityPostRequest;
import com.cookly.community.entity.CommunityPost;
import com.cookly.community.entity.CommunityPostComment;
import com.cookly.community.entity.CommunityPostImage;
import com.cookly.community.entity.CommunityPostStatus;
import com.cookly.community.repository.CommunityPostCommentRepository;
import com.cookly.community.repository.CommunityPostImageRepository;
import com.cookly.community.repository.CommunityPostRepository;
import com.cookly.interaction.dto.CommentDeletionMode;
import com.cookly.interaction.entity.CommentLifecycleStatus;
import com.cookly.interaction.service.InteractionTargetSupport;
import com.cookly.media.service.ClaimedMediaAsset;
import com.cookly.media.service.MediaAssetBindingService;
import com.cookly.recipe.entity.Recipe;
import com.cookly.user.entity.User;
import com.cookly.user.mapper.UserMapper;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Transactional Community Showcase service enforcing published-recipe linkage, full WP07
 * {@code COMMUNITY_POST_IMAGE} asset claim/release, optimistic concurrency, O(1) batch loading,
 * and 2-level comment invariants.
 */
@Service
public class CommunityServiceImpl implements CommunityService {

    public static final int DEFAULT_PAGE_SIZE = 10;
    public static final int MAX_PAGE_SIZE = 50;
    private static final int MAX_POST_TITLE_LENGTH = 200;
    private static final int MAX_POST_CONTENT_LENGTH = 5000;
    private static final int MAX_COMMENT_LENGTH = 2000;
    private static final int MAX_IMAGES_PER_POST = 4;

    private static final Sort DEFAULT_SORT = Sort.by(
            Sort.Order.desc("createdAt"),
            Sort.Order.asc("id")
    );
    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of("createdAt", "id");

    private final CommunityPostRepository postRepository;
    private final CommunityPostImageRepository imageRepository;
    private final CommunityPostCommentRepository commentRepository;
    private final InteractionTargetSupport targetSupport;
    private final MediaAssetBindingService mediaAssetBindingService;
    private final UserMapper userMapper;
    private final Clock clock;
    private final ApplicationEventPublisher eventPublisher;

    @PersistenceContext
    private EntityManager entityManager;

    public CommunityServiceImpl(
            CommunityPostRepository postRepository,
            CommunityPostImageRepository imageRepository,
            CommunityPostCommentRepository commentRepository,
            InteractionTargetSupport targetSupport,
            MediaAssetBindingService mediaAssetBindingService,
            UserMapper userMapper,
            Clock clock
    ) {
        this(
                postRepository,
                imageRepository,
                commentRepository,
                targetSupport,
                mediaAssetBindingService,
                userMapper,
                clock,
                null
        );
    }

    public CommunityServiceImpl(
            CommunityPostRepository postRepository,
            CommunityPostImageRepository imageRepository,
            CommunityPostCommentRepository commentRepository,
            InteractionTargetSupport targetSupport,
            MediaAssetBindingService mediaAssetBindingService,
            UserMapper userMapper,
            Clock clock,
            EntityManager entityManager
    ) {
        this(
                postRepository,
                imageRepository,
                commentRepository,
                targetSupport,
                mediaAssetBindingService,
                userMapper,
                clock,
                entityManager,
                null
        );
    }

    @Autowired
    public CommunityServiceImpl(
            CommunityPostRepository postRepository,
            CommunityPostImageRepository imageRepository,
            CommunityPostCommentRepository commentRepository,
            InteractionTargetSupport targetSupport,
            MediaAssetBindingService mediaAssetBindingService,
            UserMapper userMapper,
            Clock clock,
            EntityManager entityManager,
            ObjectProvider<ApplicationEventPublisher> eventPublisherProvider
    ) {
        this.postRepository = postRepository;
        this.imageRepository = imageRepository;
        this.commentRepository = commentRepository;
        this.targetSupport = targetSupport;
        this.mediaAssetBindingService = mediaAssetBindingService;
        this.userMapper = userMapper;
        this.clock = clock;
        this.entityManager = entityManager;
        this.eventPublisher = eventPublisherProvider != null ? eventPublisherProvider.getIfAvailable() : null;
    }

    @Override
    @Transactional(readOnly = true)
    public Page<CommunityPostResponse> getPosts(UUID recipeIdOrNull, Pageable pageable) {
        Pageable normalized = normalizePageable(pageable, "post");
        Page<CommunityPost> page = recipeIdOrNull != null
                ? postRepository.findActivePostsByRecipeId(recipeIdOrNull, normalized)
                : postRepository.findActivePosts(normalized);

        if (page.isEmpty()) {
            return new PageImpl<>(List.of(), normalized, page.getTotalElements());
        }

        List<CommunityPost> posts = page.getContent();
        List<UUID> postIds = posts.stream().map(CommunityPost::getId).toList();

        Map<UUID, List<CommunityPostImage>> imagesByPostId = new LinkedHashMap<>();
        for (CommunityPostImage image : imageRepository.findAllByPost_IdInOrderByPost_IdAscDisplayOrderAsc(postIds)) {
            imagesByPostId.computeIfAbsent(image.getPostId(), ignored -> new ArrayList<>()).add(image);
        }

        Map<UUID, Long> commentCountsByPostId = new LinkedHashMap<>();
        for (CommunityPostCommentRepository.PostCommentCountProjection row : commentRepository.countActiveCommentsByPostIdIn(postIds)) {
            commentCountsByPostId.put(row.getPostId(), row.getCount());
        }

        List<CommunityPostResponse> items = posts.stream()
                .map(post -> toPostResponse(
                        post,
                        post.getRecipe(),
                        post.getAuthor(),
                        imagesByPostId.getOrDefault(post.getId(), List.of()),
                        commentCountsByPostId.getOrDefault(post.getId(), 0L)
                ))
                .toList();
        return new PageImpl<>(items, normalized, page.getTotalElements());
    }

    @Override
    @Transactional(readOnly = true)
    public CommunityPostResponse getPostById(UUID postId) {
        if (postId == null) {
            throw new BadRequestException("Post ID must not be null");
        }
        CommunityPost post = postRepository.findByIdWithAuthorAndRecipe(postId)
                .filter(CommunityPost::isActive)
                .orElseThrow(() -> new ResourceNotFoundException("COMMUNITY_POST_NOT_FOUND", "Community post not found"));

        List<CommunityPostImage> images = imageRepository.findAllByPost_IdOrderByDisplayOrderAsc(postId);
        long commentCount = commentRepository.countActiveCommentsByPostIdIn(List.of(postId))
                .stream()
                .findFirst()
                .map(CommunityPostCommentRepository.PostCommentCountProjection::getCount)
                .orElse(0L);

        return toPostResponse(post, post.getRecipe(), post.getAuthor(), images, commentCount);
    }

    @Override
    @Transactional
    public CommunityPostResponse createPost(UUID currentUserId, boolean isAdmin, CreateCommunityPostRequest request) {
        if (request == null) {
            throw new BadRequestException("Community post request must not be null");
        }
        User actor = targetSupport.requireActiveUser(currentUserId);
        Recipe recipe = targetSupport.requirePublishedRecipeForInteraction(request.recipeId());
        String title = targetSupport.sanitizeOptionalPlainText(request.title(), "title", MAX_POST_TITLE_LENGTH);
        String content = targetSupport.sanitizeRequiredPlainText(request.content(), "content", MAX_POST_CONTENT_LENGTH);

        List<NormalizedPostImage> validatedImages = validateImageRequests(request.images());
        List<ResolvedPostImage> resolvedImages = resolveCreateImages(actor.getId(), isAdmin, validatedImages);

        Instant now = clock.instant();
        CommunityPost post = new CommunityPost(recipe, actor, recipe.getTitle(), title, content);
        for (int i = 0; i < resolvedImages.size(); i++) {
            ResolvedPostImage img = resolvedImages.get(i);
            post.addImage(new CommunityPostImage(img.imageUrl(), img.publicId(), i, now));
        }

        CommunityPost saved = postRepository.saveAndFlush(post);
        return toPostResponse(saved, recipe, actor, saved.getImages(), 0L);
    }

    @Override
    @Transactional
    public CommunityPostResponse updatePost(
            UUID postId,
            UUID currentUserId,
            boolean isAdmin,
            UpdateCommunityPostRequest request
    ) {
        if (postId == null) {
            throw new BadRequestException("Post ID must not be null");
        }
        if (request == null) {
            throw new BadRequestException("Community post update request must not be null");
        }
        targetSupport.requireActiveUser(currentUserId);
        String title = targetSupport.sanitizeOptionalPlainText(request.title(), "title", MAX_POST_TITLE_LENGTH);
        String content = targetSupport.sanitizeRequiredPlainText(request.content(), "content", MAX_POST_CONTENT_LENGTH);
        List<NormalizedPostImage> requestedImages = validateImageRequests(request.images());

        CommunityPost post = postRepository.findByIdForUpdate(postId)
                .orElseThrow(() -> new ResourceNotFoundException("COMMUNITY_POST_NOT_FOUND", "Community post not found"));
        if (post.isDeleted()) {
            throw new ResourceNotFoundException("COMMUNITY_POST_NOT_FOUND", "Community post not found");
        }
        if (!currentUserId.equals(post.getAuthorId())) {
            throw new ForbiddenException("Only the post author can edit this community post");
        }
        if (!post.isActive()) {
            throw new UnprocessableEntityException(
                    "COMMUNITY_POST_NOT_EDITABLE",
                    "Moderated community posts cannot be edited"
            );
        }
        if (request.version() == null || post.getVersion() != request.version().longValue()) {
            throw new ConflictException(
                    "COMMUNITY_POST_VERSION_CONFLICT",
                    "Community post was modified concurrently; refresh and retry with the latest version"
            );
        }

        long initialVersion = post.getVersion();

        Map<String, String> existingSavedUrlsByPublicId = new LinkedHashMap<>();
        for (CommunityPostImage existing : post.getImages()) {
            existingSavedUrlsByPublicId.putIfAbsent(existing.getCloudinaryPublicId(), existing.getImageUrl());
        }
        Set<String> oldPublicIds = existingSavedUrlsByPublicId.keySet();
        Set<String> requestedPublicIds = new LinkedHashSet<>();
        for (NormalizedPostImage img : requestedImages) {
            requestedPublicIds.add(img.publicId());
        }
        List<String> keptPublicIds = requestedPublicIds.stream().filter(oldPublicIds::contains).toList();
        List<String> addedPublicIds = requestedPublicIds.stream().filter(id -> !oldPublicIds.contains(id)).toList();
        List<String> removedPublicIds = oldPublicIds.stream().filter(id -> !requestedPublicIds.contains(id)).toList();

        List<ResolvedPostImage> resolvedImages = resolveUpdateImages(
                currentUserId,
                isAdmin,
                requestedImages,
                keptPublicIds,
                addedPublicIds,
                existingSavedUrlsByPublicId
        );

        Instant now = clock.instant();
        post.editContent(title, content, now);

        // Flush child image deletions before re-inserting under (post_id, display_order)/(post_id, public_id) unique keys.
        post.getImages().clear();
        postRepository.flush();
        for (int i = 0; i < resolvedImages.size(); i++) {
            ResolvedPostImage img = resolvedImages.get(i);
            post.addImage(new CommunityPostImage(img.imageUrl(), img.publicId(), i, now));
        }

        CommunityPost saved = postRepository.saveAndFlush(post);
        if (entityManager != null && saved.getVersion() == initialVersion) {
            int bumped = postRepository.incrementVersionIfUnchanged(saved.getId(), initialVersion, now);
            if (bumped == 0) {
                throw new ConflictException(
                        "COMMUNITY_POST_VERSION_CONFLICT",
                        "Community post was modified concurrently; refresh and retry with the latest version"
                );
            }
            entityManager.refresh(saved);
        }

        // Release orphaned community images ONLY after child row deletions are flushed inside the same transaction.
        if (mediaAssetBindingService != null && !removedPublicIds.isEmpty()) {
            mediaAssetBindingService.releaseRemovedAssets(removedPublicIds);
        }

        long commentCount = commentRepository.countActiveCommentsByPostIdIn(List.of(postId))
                .stream()
                .findFirst()
                .map(CommunityPostCommentRepository.PostCommentCountProjection::getCount)
                .orElse(0L);
        return toPostResponse(saved, saved.getRecipe(), saved.getAuthor(), saved.getImages(), commentCount);
    }

    @Override
    @Transactional
    public void deletePost(UUID postId, UUID currentUserId, boolean isAdmin) {
        if (postId == null) {
            throw new BadRequestException("Post ID must not be null");
        }
        targetSupport.requireActiveUser(currentUserId);

        CommunityPost post = postRepository.findByIdForUpdate(postId)
                .orElseThrow(() -> new ResourceNotFoundException("COMMUNITY_POST_NOT_FOUND", "Community post not found"));
        if (post.isDeleted()) {
            throw new ResourceNotFoundException("COMMUNITY_POST_NOT_FOUND", "Community post not found");
        }
        if (!isAdmin && !currentUserId.equals(post.getAuthorId())) {
            throw new ForbiddenException("Only the post author or an administrator can delete this community post");
        }
        if (!isAdmin && !post.isActive()) {
            throw new UnprocessableEntityException(
                    "COMMUNITY_POST_NOT_DELETABLE",
                    "Moderated community posts cannot be deleted by their author"
            );
        }

        // Soft-delete retains community_post_images rows cleanly per Cookly Catalog/Recipe media retention policy.
        post.markSoftDeleted(clock.instant());
        postRepository.saveAndFlush(post);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<CommunityCommentResponse> listPostComments(UUID postId, Pageable pageable) {
        if (postId == null) {
            throw new BadRequestException("Post ID must not be null");
        }
        if (!postRepository.existsByIdAndDeletedAtIsNullAndStatus(postId, CommunityPostStatus.ACTIVE)) {
            throw new ResourceNotFoundException("COMMUNITY_POST_NOT_FOUND", "Community post not found");
        }

        Pageable normalized = normalizePageable(pageable, "comment");
        Page<CommunityPostComment> rootsPage = commentRepository.findRootCommentsByPostId(postId, normalized);
        if (rootsPage.isEmpty()) {
            return new PageImpl<>(List.of(), normalized, rootsPage.getTotalElements());
        }

        List<UUID> rootIds = rootsPage.getContent().stream().map(CommunityPostComment::getId).toList();
        Map<UUID, List<CommunityCommentResponse>> repliesByParentId = new LinkedHashMap<>();
        for (CommunityPostComment reply : commentRepository.findActiveRepliesByParentIdIn(rootIds)) {
            repliesByParentId.computeIfAbsent(reply.getParentId(), ignored -> new ArrayList<>())
                    .add(toCommentResponse(reply, List.of()));
        }

        List<CommunityCommentResponse> items = rootsPage.getContent().stream()
                .map(root -> toCommentResponse(root, repliesByParentId.getOrDefault(root.getId(), List.of())))
                .toList();
        return new PageImpl<>(items, normalized, rootsPage.getTotalElements());
    }

    @Override
    @Transactional
    public CommunityCommentResponse createPostComment(UUID postId, UUID currentUserId, CreateCommunityCommentRequest request) {
        if (postId == null) {
            throw new BadRequestException("Post ID must not be null");
        }
        if (request == null) {
            throw new BadRequestException("Comment request must not be null");
        }
        User author = targetSupport.requireActiveUser(currentUserId);
        String content = targetSupport.sanitizeRequiredPlainText(request.content(), "content", MAX_COMMENT_LENGTH);

        CommunityPost post = postRepository.findByIdWithAuthorAndRecipe(postId)
                .filter(p -> !p.isDeleted())
                .orElseThrow(() -> new ResourceNotFoundException("COMMUNITY_POST_NOT_FOUND", "Community post not found"));
        if (!post.isActive()) {
            throw new UnprocessableEntityException(
                    "COMMUNITY_POST_NOT_ACTIVE",
                    "Only active community posts accept comments"
            );
        }

        CommunityPostComment parent = null;
        if (request.parentId() != null) {
            parent = commentRepository.findByIdForUpdate(request.parentId())
                    .orElseThrow(() -> new ResourceNotFoundException("COMMENT_NOT_FOUND", "Parent comment not found"));
            if (!postId.equals(parent.getPostId())) {
                throw new BadRequestException(
                        "COMMENT_PARENT_TARGET_MISMATCH",
                        "Parent comment belongs to a different community post"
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

        CommunityPostComment saved = commentRepository.saveAndFlush(
                new CommunityPostComment(post, author, parent, content)
        );
        publishCommunityCommentNotifications(post, author, currentUserId, parent, saved, content);
        return toCommentResponse(saved, List.of());
    }

    private void publishCommunityCommentNotifications(
            CommunityPost post,
            User author,
            UUID actorUserId,
            CommunityPostComment parent,
            CommunityPostComment saved,
            String content
    ) {
        if (eventPublisher == null) {
            return;
        }
        String actorName = author.getFullName() != null && !author.getFullName().isBlank()
                ? author.getFullName().trim()
                : "Một đầu bếp";
        String rawPostTitle = post.getTitle() != null && !post.getTitle().isBlank()
                ? post.getTitle()
                : post.getRecipeTitleSnapshot();
        String postTitle = CooklyNotificationEvent.sanitizeSnippet(rawPostTitle, 120);
        String snippet = CooklyNotificationEvent.sanitizeSnippet(content, 160);
        String actionUrl = "/community/" + post.getId();

        UUID parentAuthorId = parent != null ? parent.getAuthorId() : null;
        if (parentAuthorId != null && !Objects.equals(parentAuthorId, actorUserId)) {
            eventPublisher.publishEvent(CooklyNotificationEvent.of(
                    parentAuthorId,
                    actorUserId,
                    NotificationEventType.COMMENT_REPLIED,
                    actorName + " đã trả lời bình luận của bạn",
                    snippet.isEmpty()
                            ? actorName + " đã trả lời bình luận của bạn tại bài \"" + postTitle + "\"."
                            : "\"" + snippet + "\"",
                    NotificationReferenceType.COMMUNITY_POST,
                    post.getId(),
                    actionUrl,
                    "community:reply:" + saved.getId() + ":" + parentAuthorId
            ));
        }

        UUID postAuthorId = post.getAuthorId();
        if (postAuthorId != null
                && !Objects.equals(postAuthorId, actorUserId)
                && !Objects.equals(postAuthorId, parentAuthorId)) {
            eventPublisher.publishEvent(CooklyNotificationEvent.of(
                    postAuthorId,
                    actorUserId,
                    NotificationEventType.COMMUNITY_POST_COMMENTED,
                    "Có bình luận mới trên bài chia sẻ của bạn",
                    snippet.isEmpty()
                            ? actorName + " đã bình luận về bài \"" + postTitle + "\"."
                            : actorName + ": \"" + snippet + "\"",
                    NotificationReferenceType.COMMUNITY_POST,
                    post.getId(),
                    actionUrl,
                    "community:comment:" + saved.getId() + ":" + postAuthorId
            ));
        }
    }

    @Override
    @Transactional
    public CommunityCommentResponse updatePostComment(
            UUID commentId,
            UUID currentUserId,
            UpdateCommunityCommentRequest request
    ) {
        if (commentId == null) {
            throw new BadRequestException("Comment ID must not be null");
        }
        if (request == null) {
            throw new BadRequestException("Comment update request must not be null");
        }
        targetSupport.requireActiveUser(currentUserId);
        String content = targetSupport.sanitizeRequiredPlainText(request.content(), "content", MAX_COMMENT_LENGTH);

        CommunityPostComment comment = commentRepository.findByIdForUpdate(commentId)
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
        CommunityPostComment saved = commentRepository.saveAndFlush(comment);
        return toCommentResponse(saved, List.of());
    }

    @Override
    @Transactional
    public CommunityCommentDeletionResponse deletePostComment(UUID commentId, UUID currentUserId) {
        if (commentId == null) {
            throw new BadRequestException("Comment ID must not be null");
        }
        targetSupport.requireActiveUser(currentUserId);

        CommunityPostComment snapshot = commentRepository.findById(commentId)
                .orElseThrow(() -> new ResourceNotFoundException("COMMENT_NOT_FOUND", "Comment not found"));
        if (snapshot.isDeleted()) {
            throw new ResourceNotFoundException("COMMENT_NOT_FOUND", "Comment not found");
        }

        // Fixed top-down lock order (root parent -> reply) guarantees deadlock-free serialization.
        UUID parentId = snapshot.getParentId();
        CommunityPostComment lockedParent = parentId != null
                ? commentRepository.findByIdForUpdate(parentId).orElse(null)
                : null;
        CommunityPostComment target = commentRepository.findByIdForUpdate(commentId)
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

        UUID targetPostId = target.getPostId();
        if (target.isRoot()) {
            boolean hasActiveReplies = commentRepository.existsByParent_IdAndDeletedAtIsNullAndLifecycleStatus(
                    target.getId(),
                    CommentLifecycleStatus.ACTIVE
            );
            if (hasActiveReplies) {
                target.markDeletedPlaceholder();
                commentRepository.saveAndFlush(target);
                return new CommunityCommentDeletionResponse(
                        target.getId(),
                        targetPostId,
                        CommentLifecycleStatus.DELETED_PLACEHOLDER,
                        CommentDeletionMode.PLACEHOLDER,
                        true
                );
            }
            target.markSoftDeleted(clock.instant());
            commentRepository.saveAndFlush(target);
            return new CommunityCommentDeletionResponse(
                    target.getId(),
                    targetPostId,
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

        return new CommunityCommentDeletionResponse(
                target.getId(),
                targetPostId,
                CommentLifecycleStatus.DELETED,
                CommentDeletionMode.REMOVED,
                false
        );
    }

    private List<NormalizedPostImage> validateImageRequests(List<CommunityImageRequest> rawImages) {
        if (rawImages == null || rawImages.isEmpty()) {
            return List.of();
        }
        if (rawImages.size() > MAX_IMAGES_PER_POST) {
            throw new BadRequestException(
                    "TOO_MANY_IMAGES",
                    "A community post may contain at most " + MAX_IMAGES_PER_POST + " images"
            );
        }
        Set<String> seenPublicIds = new LinkedHashSet<>();
        List<NormalizedPostImage> result = new ArrayList<>(rawImages.size());
        for (int i = 0; i < rawImages.size(); i++) {
            CommunityImageRequest item = rawImages.get(i);
            if (item == null) {
                throw new BadRequestException("VALIDATION_ERROR", "Image item must not be null");
            }
            String publicId = NormalizationUtils.trimToNull(item.publicId(), 255, "publicId");
            if (publicId == null) {
                throw new BadRequestException("VALIDATION_ERROR", "Image publicId must not be blank");
            }
            if (!seenPublicIds.add(publicId)) {
                throw new BadRequestException(
                        "DUPLICATE_MEDIA_PUBLIC_ID",
                        "Duplicate image publicId in request: " + publicId
                );
            }
            String imageUrl = NormalizationUtils.trimToNull(item.imageUrl(), 500, "imageUrl");
            int order = item.displayOrder() != null ? item.displayOrder() : i;
            result.add(new NormalizedPostImage(publicId, imageUrl, order));
        }
        result.sort(java.util.Comparator.comparingInt(NormalizedPostImage::displayOrder));
        return List.copyOf(result);
    }

    private List<ResolvedPostImage> resolveCreateImages(
            UUID actorUserId,
            boolean isAdmin,
            List<NormalizedPostImage> images
    ) {
        if (images.isEmpty()) {
            return List.of();
        }
        if (mediaAssetBindingService == null) {
            return images.stream()
                    .map(img -> new ResolvedPostImage(img.publicId(), requireHttpsFallbackUrl(img.fallbackUrl())))
                    .toList();
        }
        List<String> publicIds = images.stream().map(NormalizedPostImage::publicId).toList();
        Map<String, ClaimedMediaAsset> claimedByPublicId =
                mediaAssetBindingService.claimCommunityPostImages(actorUserId, isAdmin, publicIds);
        List<ResolvedPostImage> resolved = new ArrayList<>(images.size());
        for (NormalizedPostImage img : images) {
            ClaimedMediaAsset claimed = claimedByPublicId.get(img.publicId());
            if (claimed != null) {
                resolved.add(new ResolvedPostImage(claimed.publicId(), claimed.secureUrl()));
            } else {
                resolved.add(new ResolvedPostImage(img.publicId(), requireHttpsFallbackUrl(img.fallbackUrl())));
            }
        }
        return resolved;
    }

    private List<ResolvedPostImage> resolveUpdateImages(
            UUID actorUserId,
            boolean isAdmin,
            List<NormalizedPostImage> images,
            List<String> keptPublicIds,
            List<String> addedPublicIds,
            Map<String, String> existingSavedUrlsByPublicId
    ) {
        if (images.isEmpty()) {
            return List.of();
        }
        if (mediaAssetBindingService == null) {
            return images.stream()
                    .map(img -> {
                        String url = existingSavedUrlsByPublicId.getOrDefault(img.publicId(), img.fallbackUrl());
                        return new ResolvedPostImage(img.publicId(), requireHttpsFallbackUrl(url));
                    })
                    .toList();
        }
        Map<String, ClaimedMediaAsset> newlyClaimed = addedPublicIds.isEmpty()
                ? Map.of()
                : mediaAssetBindingService.claimCommunityPostImages(actorUserId, isAdmin, addedPublicIds);
        Map<String, String> keptTrustedUrls = keptPublicIds.isEmpty()
                ? Map.of()
                : mediaAssetBindingService.resolveExistingCommunityPostImageUrls(
                        keptPublicIds,
                        existingSavedUrlsByPublicId
                );

        List<ResolvedPostImage> resolved = new ArrayList<>(images.size());
        for (NormalizedPostImage img : images) {
            ClaimedMediaAsset claimed = newlyClaimed.get(img.publicId());
            String trustedUrl = claimed != null ? claimed.secureUrl() : keptTrustedUrls.get(img.publicId());
            if (trustedUrl != null) {
                resolved.add(new ResolvedPostImage(
                        claimed != null ? claimed.publicId() : img.publicId(),
                        trustedUrl
                ));
            } else {
                resolved.add(new ResolvedPostImage(img.publicId(), requireHttpsFallbackUrl(img.fallbackUrl())));
            }
        }
        return resolved;
    }

    private static String requireHttpsFallbackUrl(String url) {
        if (url == null || !url.toLowerCase(Locale.ROOT).startsWith("https://")) {
            throw new BadRequestException("MEDIA_URL_INVALID", "Community image URL must use https://");
        }
        return url;
    }

    private CommunityPostResponse toPostResponse(
            CommunityPost post,
            Recipe recipe,
            User author,
            List<CommunityPostImage> images,
            long commentCount
    ) {
        boolean recipeAvailable = recipe != null && recipe.isPublished() && recipe.getDeletedAt() == null;
        String recipeSlug = recipeAvailable ? recipe.getSlug() : null;
        String recipeTitle = recipe != null && recipe.getTitle() != null
                ? recipe.getTitle()
                : post.getRecipeTitleSnapshot();

        List<CommunityPostImageResponse> mappedImages = images.stream()
                .map(img -> new CommunityPostImageResponse(
                        img.getId(),
                        img.getImageUrl(),
                        img.getCloudinaryPublicId(),
                        img.getDisplayOrder()
                ))
                .toList();

        return new CommunityPostResponse(
                post.getId(),
                post.getRecipeId(),
                recipeSlug,
                recipeTitle,
                recipeAvailable,
                author != null ? userMapper.toSummaryResponse(author) : null,
                post.getTitle(),
                post.getContent(),
                post.getStatus(),
                mappedImages,
                commentCount,
                post.getEditedAt(),
                post.getVersion(),
                post.getCreatedAt(),
                post.getUpdatedAt()
        );
    }

    private CommunityCommentResponse toCommentResponse(
            CommunityPostComment comment,
            List<CommunityCommentResponse> replies
    ) {
        boolean placeholder = comment.isPlaceholder();
        return new CommunityCommentResponse(
                comment.getId(),
                comment.getPostId(),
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

    private Pageable normalizePageable(Pageable pageable, String resourceLabel) {
        if (pageable == null || pageable.isUnpaged()) {
            return PageRequest.of(0, DEFAULT_PAGE_SIZE, DEFAULT_SORT);
        }
        Pageable normalized = PaginationUtils.normalizePageable(pageable, DEFAULT_SORT, ALLOWED_SORT_FIELDS, resourceLabel);
        int clampedSize = Math.min(normalized.getPageSize(), MAX_PAGE_SIZE);
        Sort sort = targetSupport.withDeterministicIdTieBreaker(normalized.getSort());
        return PageRequest.of(normalized.getPageNumber(), clampedSize, sort);
    }

    private record NormalizedPostImage(String publicId, String fallbackUrl, int displayOrder) {
    }

    private record ResolvedPostImage(String publicId, String imageUrl) {
    }
}
