package com.cookly.interaction.service;

import com.cookly.common.dto.PageMeta;
import com.cookly.common.event.CooklyNotificationEvent;
import com.cookly.common.event.NotificationEventType;
import com.cookly.common.event.NotificationReferenceType;
import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.ConflictException;
import com.cookly.common.exception.DuplicateResourceException;
import com.cookly.common.exception.ResourceNotFoundException;
import com.cookly.common.exception.UnprocessableEntityException;
import com.cookly.common.util.PaginationUtils;
import com.cookly.common.util.PostgresConstraintUtils;
import com.cookly.interaction.dto.CreateRecipeReviewRequest;
import com.cookly.interaction.dto.RecipeReviewListResponse;
import com.cookly.interaction.dto.RecipeReviewResponse;
import com.cookly.interaction.dto.RecipeReviewSummaryResponse;
import com.cookly.interaction.dto.UpdateRecipeReviewRequest;
import com.cookly.interaction.entity.Review;
import com.cookly.interaction.repository.FavoriteRepository;
import com.cookly.interaction.repository.ReviewRepository;
import com.cookly.recipe.entity.Recipe;
import com.cookly.recipe.entity.RecipeEngagementStats;
import com.cookly.recipe.repository.RecipeEngagementStatsRepository;
import com.cookly.recipe.repository.RecipeRepository;
import com.cookly.user.entity.User;
import com.cookly.user.mapper.UserMapper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Transactional review & rating service enforcing self-review prevention, partial-unique duplicate
 * protection, optimistic edit concurrency, fixed lock ordering ({@code recipe_engagement_stats}
 * then {@code reviews}), and SQL aggregate recomputation decoupled from {@code recipes.version}.
 */
@Service
public class ReviewServiceImpl implements ReviewService {

    public static final int DEFAULT_PAGE_SIZE = 10;
    public static final int MAX_PAGE_SIZE = 50;
    private static final int MAX_COMMENT_LENGTH = 2000;
    private static final String UNIQUE_ACTIVE_REVIEW_CONSTRAINT = "uq_reviews_recipe_user_active";
    private static final Sort DEFAULT_SORT = Sort.by(
            Sort.Order.desc("createdAt"),
            Sort.Order.asc("id")
    );
    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of("createdAt", "rating", "id");

    private final ReviewRepository reviewRepository;
    private final FavoriteRepository favoriteRepository;
    private final RecipeRepository recipeRepository;
    private final RecipeEngagementStatsRepository statsRepository;
    private final ReviewEngagementSyncService statsSync;
    private final InteractionTargetSupport targetSupport;
    private final UserMapper userMapper;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    public ReviewServiceImpl(
            ReviewRepository reviewRepository,
            FavoriteRepository favoriteRepository,
            RecipeRepository recipeRepository,
            RecipeEngagementStatsRepository statsRepository,
            InteractionTargetSupport targetSupport,
            UserMapper userMapper,
            Clock clock
    ) {
        this(
                reviewRepository,
                favoriteRepository,
                recipeRepository,
                statsRepository,
                new ReviewEngagementSyncService(reviewRepository, statsRepository),
                targetSupport,
                userMapper,
                clock
        );
    }

    public ReviewServiceImpl(
            ReviewRepository reviewRepository,
            FavoriteRepository favoriteRepository,
            RecipeRepository recipeRepository,
            RecipeEngagementStatsRepository statsRepository,
            ReviewEngagementSyncService statsSync,
            InteractionTargetSupport targetSupport,
            UserMapper userMapper,
            Clock clock
    ) {
        this(
                reviewRepository,
                favoriteRepository,
                recipeRepository,
                statsRepository,
                statsSync,
                targetSupport,
                userMapper,
                null,
                clock
        );
    }

    @Autowired
    public ReviewServiceImpl(
            ReviewRepository reviewRepository,
            FavoriteRepository favoriteRepository,
            RecipeRepository recipeRepository,
            RecipeEngagementStatsRepository statsRepository,
            ReviewEngagementSyncService statsSync,
            InteractionTargetSupport targetSupport,
            UserMapper userMapper,
            ObjectProvider<ApplicationEventPublisher> eventPublisherProvider,
            Clock clock
    ) {
        this.reviewRepository = reviewRepository;
        this.favoriteRepository = favoriteRepository;
        this.recipeRepository = recipeRepository;
        this.statsRepository = statsRepository;
        this.statsSync = statsSync;
        this.targetSupport = targetSupport;
        this.userMapper = userMapper;
        this.eventPublisher = eventPublisherProvider != null ? eventPublisherProvider.getIfAvailable() : null;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public RecipeReviewListResponse getRecipeReviews(
            UUID recipeId,
            UUID viewerIdOrNull,
            Integer ratingFilter,
            Pageable pageable
    ) {
        targetSupport.requirePubliclyVisibleRecipe(recipeId);
        if (ratingFilter != null && (ratingFilter < 1 || ratingFilter > 5)) {
            throw new BadRequestException("INVALID_RATING", "Rating filter must be between 1 and 5");
        }

        Pageable normalized = normalizeReviewPageable(pageable);
        Page<Review> reviewPage = ratingFilter == null
                ? reviewRepository.findVisibleByRecipeId(recipeId, normalized)
                : reviewRepository.findVisibleByRecipeIdAndRating(recipeId, ratingFilter.shortValue(), normalized);

        RecipeEngagementStats stats = statsRepository.findById(recipeId).orElse(null);
        BigDecimal averageRating = stats != null && stats.getAverageRating() != null
                ? stats.getAverageRating()
                : ReviewEngagementSyncService.ZERO_RATING;
        int reviewCount = stats != null ? stats.getReviewCount() : 0;

        RecipeReviewSummaryResponse summary = buildSummaryResponse(recipeId, averageRating, reviewCount);

        RecipeReviewResponse myReview = null;
        if (viewerIdOrNull != null) {
            myReview = reviewRepository.findByRecipe_IdAndUser_IdAndDeletedAtIsNull(recipeId, viewerIdOrNull)
                    .filter(Review::isVisible)
                    .map(review -> toResponse(review, null))
                    .orElse(null);
        }

        List<RecipeReviewResponse> items = reviewPage.getContent().stream()
                .map(review -> toResponse(review, null))
                .toList();

        return new RecipeReviewListResponse(summary, myReview, items, PageMeta.from(reviewPage));
    }

    @Override
    @Transactional
    public RecipeReviewResponse createReview(UUID recipeId, UUID currentUserId, CreateRecipeReviewRequest request) {
        if (request == null) {
            throw new BadRequestException("Review request must not be null");
        }
        User reviewer = targetSupport.requireActiveUser(currentUserId);
        String comment = targetSupport.sanitizeOptionalPlainText(request.comment(), "comment", MAX_COMMENT_LENGTH);
        short rating = requireValidRating(request.rating());

        Recipe recipe = targetSupport.requirePublishedRecipeForInteraction(recipeId);
        if (recipe.getAuthor() != null && currentUserId.equals(recipe.getAuthor().getId())) {
            throw new UnprocessableEntityException(
                    "SELF_REVIEW_NOT_ALLOWED",
                    "Recipe authors cannot review their own recipes"
            );
        }

        // Fixed lock hierarchy: always lock recipe_engagement_stats FOR UPDATE before touching reviews.
        lockEngagementStatsRow(recipeId);

        if (reviewRepository.findByRecipe_IdAndUser_IdAndDeletedAtIsNull(recipeId, currentUserId).isPresent()) {
            throw new DuplicateResourceException(
                    "REVIEW_ALREADY_EXISTS",
                    "You have already submitted an active review for this recipe"
            );
        }

        Review saved;
        try {
            saved = reviewRepository.saveAndFlush(new Review(recipe, reviewer, rating, comment));
        } catch (DataIntegrityViolationException ex) {
            if (PostgresConstraintUtils.findUniqueConstraintViolationName(ex)
                    .filter(UNIQUE_ACTIVE_REVIEW_CONSTRAINT::equals)
                    .isPresent()) {
                throw new DuplicateResourceException(
                        "REVIEW_ALREADY_EXISTS",
                        "You have already submitted an active review for this recipe"
                );
            }
            throw ex;
        }

        RecipeReviewSummaryResponse summary = recomputeAndPersistReviewStats(recipeId);
        if (eventPublisher != null && recipe.getAuthor() != null && !recipe.getAuthor().getId().equals(currentUserId)) {
            String actorName = reviewer.getFullName() != null && !reviewer.getFullName().isBlank()
                    ? reviewer.getFullName().trim()
                    : "Một người dùng";
            String recipeTitle = CooklyNotificationEvent.sanitizeSnippet(recipe.getTitle(), 120);
            String actionUrl = recipe.getSlug() != null ? "/recipes/" + recipe.getSlug() : null;
            eventPublisher.publishEvent(CooklyNotificationEvent.of(
                    recipe.getAuthor().getId(),
                    currentUserId,
                    NotificationEventType.REVIEW_CREATED,
                    "Có đánh giá mới cho công thức của bạn",
                    actorName + " đã đánh giá " + rating + " sao cho công thức \"" + recipeTitle + "\".",
                    NotificationReferenceType.RECIPE,
                    recipe.getId(),
                    actionUrl,
                    "review:create:" + saved.getId()
            ));
        }
        return toResponse(saved, summary);
    }

    @Override
    @Transactional
    public RecipeReviewResponse updateMyReview(UUID recipeId, UUID currentUserId, UpdateRecipeReviewRequest request) {
        if (request == null) {
            throw new BadRequestException("Review update request must not be null");
        }
        targetSupport.requireActiveUser(currentUserId);
        String comment = targetSupport.sanitizeOptionalPlainText(request.comment(), "comment", MAX_COMMENT_LENGTH);
        short rating = requireValidRating(request.rating());
        targetSupport.requirePublishedRecipeForInteraction(recipeId);

        // Fixed lock hierarchy: stats row first, then user's active review row FOR UPDATE.
        lockEngagementStatsRow(recipeId);
        Review review = reviewRepository.findByRecipeIdAndUserIdAndDeletedAtIsNullForUpdate(recipeId, currentUserId)
                .orElseThrow(() -> new ResourceNotFoundException("REVIEW_NOT_FOUND", "Active review not found"));

        if (review.isHiddenByModeration()) {
            throw new UnprocessableEntityException(
                    "REVIEW_HIDDEN_BY_MODERATION",
                    "Hidden reviews cannot be modified"
            );
        }
        if (request.version() == null || review.getVersion() != request.version().longValue()) {
            throw new ConflictException(
                    "REVIEW_VERSION_CONFLICT",
                    "Review was modified concurrently; refresh and retry with the latest version"
            );
        }

        review.updateContent(rating, comment);
        Review saved = reviewRepository.saveAndFlush(review);

        RecipeReviewSummaryResponse summary = recomputeAndPersistReviewStats(recipeId);
        return toResponse(saved, summary);
    }

    @Override
    @Transactional
    public RecipeReviewSummaryResponse deleteMyReview(UUID recipeId, UUID currentUserId) {
        targetSupport.requireActiveUser(currentUserId);
        targetSupport.requireNonDeletedRecipe(recipeId);

        // Fixed lock hierarchy: stats row first, then user's active review row FOR UPDATE.
        lockEngagementStatsRow(recipeId);
        Review review = reviewRepository.findByRecipeIdAndUserIdAndDeletedAtIsNullForUpdate(recipeId, currentUserId)
                .orElseThrow(() -> new ResourceNotFoundException("REVIEW_NOT_FOUND", "Active review not found"));

        if (review.isHiddenByModeration()) {
            throw new UnprocessableEntityException(
                    "REVIEW_HIDDEN_BY_MODERATION",
                    "Hidden reviews cannot be deleted by their author"
            );
        }

        review.softDelete(clock.instant());
        reviewRepository.saveAndFlush(review);

        return recomputeAndPersistReviewStats(recipeId);
    }

    @Override
    @Transactional
    public RecipeReviewSummaryResponse reconcileRecipeStats(UUID recipeId) {
        if (recipeId == null) {
            throw new BadRequestException("Recipe ID must not be null");
        }
        recipeRepository.findById(recipeId)
                .orElseThrow(() -> new ResourceNotFoundException("RECIPE_NOT_FOUND", "Recipe not found"));

        lockEngagementStatsRow(recipeId);
        long favoriteCount = favoriteRepository.countByRecipe_Id(recipeId);
        ReviewEngagementSyncService.VisibleMetrics metrics = statsSync.computeVisibleMetrics(recipeId);
        statsRepository.updateAllMetrics(
                recipeId,
                favoriteCount,
                metrics.reviewCount(),
                metrics.ratingSum(),
                metrics.averageRating()
        );
        return buildSummaryResponse(recipeId, metrics.averageRating(), metrics.reviewCount());
    }

    private void lockEngagementStatsRow(UUID recipeId) {
        statsSync.lockEngagementStatsRow(recipeId);
    }

    private RecipeReviewSummaryResponse recomputeAndPersistReviewStats(UUID recipeId) {
        return statsSync.recomputeAndPersistReviewStats(recipeId);
    }

    private RecipeReviewSummaryResponse buildSummaryResponse(
            UUID recipeId,
            BigDecimal averageRating,
            int reviewCount
    ) {
        return statsSync.buildSummaryResponse(recipeId, averageRating, reviewCount);
    }

    private RecipeReviewResponse toResponse(Review review, RecipeReviewSummaryResponse summary) {
        return new RecipeReviewResponse(
                review.getId(),
                review.getRecipeId(),
                review.getUser() != null ? userMapper.toSummaryResponse(review.getUser()) : null,
                review.getRating(),
                review.getComment(),
                review.getModerationStatus(),
                review.getVersion(),
                review.getCreatedAt(),
                review.getUpdatedAt(),
                summary
        );
    }

    private Pageable normalizeReviewPageable(Pageable pageable) {
        if (pageable == null || pageable.isUnpaged()) {
            return PageRequest.of(0, DEFAULT_PAGE_SIZE, DEFAULT_SORT);
        }
        Pageable normalized = PaginationUtils.normalizePageable(pageable, DEFAULT_SORT, ALLOWED_SORT_FIELDS, "review");
        int clampedSize = Math.min(normalized.getPageSize(), MAX_PAGE_SIZE);
        Sort sort = targetSupport.withDeterministicIdTieBreaker(normalized.getSort());
        return PageRequest.of(normalized.getPageNumber(), clampedSize, sort);
    }

    private static short requireValidRating(Integer rating) {
        if (rating == null || rating < 1 || rating > 5) {
            throw new BadRequestException("INVALID_RATING", "Rating must be between 1 and 5");
        }
        return rating.shortValue();
    }
}
