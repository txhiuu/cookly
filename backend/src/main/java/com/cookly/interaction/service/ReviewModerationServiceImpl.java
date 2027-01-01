package com.cookly.interaction.service;

import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.ResourceNotFoundException;
import com.cookly.common.exception.UnprocessableEntityException;
import com.cookly.common.util.PaginationUtils;
import com.cookly.interaction.dto.AdminReviewDetailResponse;
import com.cookly.interaction.dto.RecipeReviewSummaryResponse;
import com.cookly.interaction.dto.RestoreReviewRequest;
import com.cookly.interaction.dto.ReviewModerationLogResponse;
import com.cookly.interaction.entity.Review;
import com.cookly.interaction.entity.ReviewModerationStatus;
import com.cookly.interaction.repository.ReviewRepository;
import com.cookly.recipe.entity.ModerationLog;
import com.cookly.recipe.entity.Recipe;
import com.cookly.recipe.repository.ModerationLogRepository;
import com.cookly.user.entity.User;
import com.cookly.user.mapper.UserMapper;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Administrative moderation service managing review inspection, coordinated hiding,
 * conditional restore ({@code If-Match} / {@code RESTORE_REVIEW}), and SQL engagement stats sync.
 */
@Service
public class ReviewModerationServiceImpl implements ReviewModerationService {

    private static final int MAX_REASON_LENGTH = 1000;

    private final ReviewRepository reviewRepository;
    private final ModerationLogRepository moderationLogRepository;
    private final ReviewEngagementSyncService statsSync;
    private final InteractionTargetSupport targetSupport;
    private final UserMapper userMapper;
    private final Clock clock;

    public ReviewModerationServiceImpl(
            ReviewRepository reviewRepository,
            ModerationLogRepository moderationLogRepository,
            ReviewEngagementSyncService statsSync,
            InteractionTargetSupport targetSupport,
            UserMapper userMapper,
            Clock clock
    ) {
        this.reviewRepository = reviewRepository;
        this.moderationLogRepository = moderationLogRepository;
        this.statsSync = statsSync;
        this.targetSupport = targetSupport;
        this.userMapper = userMapper;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public AdminReviewDetailResponse getAdminReviewDetail(UUID reviewId) {
        if (reviewId == null) {
            throw new BadRequestException("Review ID must not be null");
        }
        Review review = reviewRepository.findByIdWithDetails(reviewId)
                .orElseThrow(() -> new ResourceNotFoundException("REVIEW_NOT_FOUND", "Review not found"));
        ReviewEngagementSyncService.VisibleMetrics metrics = statsSync.computeVisibleMetrics(review.getRecipeId());
        RecipeReviewSummaryResponse summary = statsSync.buildSummaryResponse(
                review.getRecipeId(),
                metrics.averageRating(),
                metrics.reviewCount()
        );
        return toAdminDetailResponse(review, review.getRecipe(), summary);
    }

    @Override
    @Transactional
    public AdminReviewDetailResponse restoreModeratedReview(
            UUID reviewId,
            UUID adminUserId,
            String ifMatchHeader,
            RestoreReviewRequest request
    ) {
        if (reviewId == null) {
            throw new BadRequestException("Review ID must not be null");
        }
        String validatedIfMatch = ReviewEtagSupport.parseSingleStrongEtag(ifMatchHeader);
        String sanitizedReason = targetSupport.sanitizeOptionalPlainText(
                request != null ? request.reason() : null,
                "reason",
                MAX_REASON_LENGTH
        );
        User admin = targetSupport.requireActiveUser(adminUserId);

        // Read immutable parent recipeId first, then lock recipe_engagement_stats BEFORE reviews
        // to match the global lock hierarchy across reviews, favorites, and moderation.
        UUID recipeId = reviewRepository.findRecipeIdById(reviewId)
                .orElseThrow(() -> new ResourceNotFoundException("REVIEW_NOT_FOUND", "Review not found"));
        statsSync.lockEngagementStatsRow(recipeId);

        Review review = reviewRepository.findByIdForUpdate(reviewId)
                .orElseThrow(() -> new ResourceNotFoundException("REVIEW_NOT_FOUND", "Review not found"));
        ReviewEtagSupport.assertMatchesCurrent(validatedIfMatch, review);

        if (review.isDeleted()) {
            throw new UnprocessableEntityException(
                    "REVIEW_DELETED_CANNOT_BE_RESTORED",
                    "User soft-deleted reviews cannot be restored"
            );
        }
        if (review.getModerationStatus() != ReviewModerationStatus.HIDDEN_BY_MODERATION) {
            throw new UnprocessableEntityException(
                    "REVIEW_NOT_HIDDEN",
                    "Only reviews in HIDDEN_BY_MODERATION status can be restored"
            );
        }

        Instant now = clock.instant();
        review.restoreByModeration();
        Review saved = reviewRepository.saveAndFlush(review);

        RecipeReviewSummaryResponse summary = statsSync.recomputeAndPersistReviewStats(recipeId);
        Recipe recipe = saved.getRecipe();
        moderationLogRepository.saveAndFlush(ModerationLog.forReviewRestore(
                recipe,
                saved.getId(),
                admin,
                ReviewModerationStatus.HIDDEN_BY_MODERATION.name(),
                ReviewModerationStatus.VISIBLE.name(),
                sanitizedReason,
                now
        ));

        return toAdminDetailResponse(saved, recipe, summary);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<ReviewModerationLogResponse> getReviewModerationLogs(UUID reviewId, Pageable pageable) {
        if (reviewId == null) {
            throw new BadRequestException("Review ID must not be null");
        }
        if (!reviewRepository.existsById(reviewId)) {
            throw new ResourceNotFoundException("REVIEW_NOT_FOUND", "Review not found");
        }
        Pageable normalized = PaginationUtils.normalizeUnsortedPageable(pageable);
        Page<ModerationLog> logs = moderationLogRepository.findAllByReviewIdOrderByCreatedAtDescIdDesc(reviewId, normalized);
        List<ReviewModerationLogResponse> items = logs.getContent().stream()
                .map(entry -> new ReviewModerationLogResponse(
                        entry.getId(),
                        entry.getReviewId(),
                        entry.getRecipe().getId(),
                        entry.getActor() != null ? userMapper.toSummaryResponse(entry.getActor()) : null,
                        entry.getAction(),
                        entry.getFromStatusValue(),
                        entry.getToStatusValue(),
                        entry.getReason(),
                        entry.getCreatedAt()
                ))
                .toList();
        return new PageImpl<>(items, normalized, logs.getTotalElements());
    }

    @Override
    @Transactional
    public String hideReviewByModerationLocked(UUID reviewId, User admin, String reason) {
        if (reviewId == null) {
            throw new BadRequestException("Review ID must not be null");
        }
        Objects.requireNonNull(admin, "admin must not be null");

        UUID recipeId = reviewRepository.findRecipeIdById(reviewId)
                .orElseThrow(() -> new ResourceNotFoundException("REVIEW_NOT_FOUND", "Review not found"));
        statsSync.lockEngagementStatsRow(recipeId);

        Review review = reviewRepository.findByIdForUpdate(reviewId)
                .orElseThrow(() -> new ResourceNotFoundException("REVIEW_NOT_FOUND", "Review not found"));

        if (review.isDeleted()) {
            throw new UnprocessableEntityException(
                    "TARGET_UNAVAILABLE_FOR_MODERATION",
                    "Target review was soft-deleted and is no longer active"
            );
        }
        if (review.isHiddenByModeration()) {
            throw new UnprocessableEntityException(
                    "TARGET_ALREADY_MODERATED",
                    "Target review is already hidden by moderation"
            );
        }

        String preModerationSnapshot = ReviewModerationService.formatReviewSnapshot(review.getRating(), review.getComment());
        review.hideByModeration(admin, reason, clock.instant());
        reviewRepository.saveAndFlush(review);
        statsSync.recomputeAndPersistReviewStats(recipeId);
        return preModerationSnapshot;
    }

    private AdminReviewDetailResponse toAdminDetailResponse(
            Review review,
            Recipe recipe,
            RecipeReviewSummaryResponse summary
    ) {
        return new AdminReviewDetailResponse(
                review.getId(),
                recipe.getId(),
                recipe.getTitle(),
                recipe.getStatus(),
                review.getUser() != null ? userMapper.toSummaryResponse(review.getUser()) : null,
                review.getRating(),
                review.getComment(),
                review.getModerationStatus(),
                review.getModerationReason(),
                review.getModeratedBy() != null ? userMapper.toSummaryResponse(review.getModeratedBy()) : null,
                review.getModeratedAt(),
                review.getVersion(),
                review.getDeletedAt(),
                review.getCreatedAt(),
                review.getUpdatedAt(),
                summary
        );
    }
}
