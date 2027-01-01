package com.cookly.interaction.service;

import com.cookly.category.entity.Category;
import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.ConflictException;
import com.cookly.common.exception.DuplicateResourceException;
import com.cookly.common.exception.ResourceNotFoundException;
import com.cookly.common.exception.UnprocessableEntityException;
import com.cookly.interaction.dto.CreateRecipeReviewRequest;
import com.cookly.interaction.dto.RecipeReviewListResponse;
import com.cookly.interaction.dto.RecipeReviewResponse;
import com.cookly.interaction.dto.RecipeReviewSummaryResponse;
import com.cookly.interaction.dto.UpdateRecipeReviewRequest;
import com.cookly.interaction.entity.Review;
import com.cookly.interaction.entity.ReviewModerationStatus;
import com.cookly.interaction.repository.FavoriteRepository;
import com.cookly.interaction.repository.ReviewRepository;
import com.cookly.recipe.entity.Recipe;
import com.cookly.recipe.entity.RecipeDifficulty;
import com.cookly.recipe.entity.RecipeEngagementStats;
import com.cookly.recipe.entity.RecipeSourceType;
import com.cookly.recipe.entity.RecipeStatus;
import com.cookly.recipe.repository.RecipeEngagementStatsRepository;
import com.cookly.recipe.repository.RecipeRepository;
import com.cookly.user.entity.User;
import com.cookly.user.mapper.UserMapper;
import com.cookly.user.repository.UserRepository;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReviewServiceUnitTest {

    @Mock
    private ReviewRepository reviewRepository;
    @Mock
    private FavoriteRepository favoriteRepository;
    @Mock
    private RecipeRepository recipeRepository;
    @Mock
    private RecipeEngagementStatsRepository statsRepository;
    @Mock
    private UserRepository userRepository;

    private ReviewServiceImpl reviewService;
    private UserMapper userMapper;

    private UUID recipeId;
    private UUID authorId;
    private UUID reviewerId;
    private User author;
    private User reviewer;
    private Recipe publishedRecipe;

    @BeforeEach
    void setUp() {
        userMapper = new UserMapper();
        InteractionTargetSupport targetSupport = new InteractionTargetSupport(userRepository, recipeRepository);
        Clock fixedClock = Clock.fixed(Instant.parse("2026-12-30T10:00:00Z"), ZoneOffset.UTC);
        reviewService = new ReviewServiceImpl(
                reviewRepository,
                favoriteRepository,
                recipeRepository,
                statsRepository,
                targetSupport,
                userMapper,
                fixedClock
        );

        authorId = UUID.randomUUID();
        reviewerId = UUID.randomUUID();
        recipeId = UUID.randomUUID();

        author = new User("author@cookly.vn", "author_chef", "$2a$10$hash", "Chef Author");
        ReflectionTestUtils.setField(author, "id", authorId);
        reviewer = new User("reviewer@cookly.vn", "reviewer_lan", "$2a$10$hash", "Lan Reviewer");
        ReflectionTestUtils.setField(reviewer, "id", reviewerId);

        Category category = new Category("CAT", "Món nước", "mon-nuoc", null, null, null, 0, true);
        publishedRecipe = new Recipe("REC-1", "Phở Bò", "pho-bo", category, author, RecipeDifficulty.EASY, 10, 20, 2, RecipeSourceType.MANUAL);
        ReflectionTestUtils.setField(publishedRecipe, "id", recipeId);
        publishedRecipe.setStatus(RecipeStatus.PUBLISHED);
    }

    @Test
    void shouldCreateReviewWithStrictLockOrderAndRejectSelfReviewOrHtmlOrDuplicateRace() {
        when(userRepository.findByIdAndDeletedAtIsNull(authorId)).thenReturn(Optional.of(author));
        when(userRepository.findByIdAndDeletedAtIsNull(reviewerId)).thenReturn(Optional.of(reviewer));
        when(recipeRepository.findByIdAndDeletedAtIsNull(recipeId)).thenReturn(Optional.of(publishedRecipe));

        // Self-review must fail with 422 SELF_REVIEW_NOT_ALLOWED
        assertThatThrownBy(() -> reviewService.createReview(
                recipeId,
                authorId,
                new CreateRecipeReviewRequest(5, "My own dish")
        ))
                .isInstanceOf(UnprocessableEntityException.class)
                .hasFieldOrPropertyWithValue("errorCode", "SELF_REVIEW_NOT_ALLOWED");

        // HTML markup rejected with 400 INVALID_TEXT_INPUT
        assertThatThrownBy(() -> reviewService.createReview(
                recipeId,
                reviewerId,
                new CreateRecipeReviewRequest(5, "<script>alert(1)</script>")
        ))
                .isInstanceOf(BadRequestException.class)
                .hasFieldOrPropertyWithValue("errorCode", "INVALID_TEXT_INPUT");

        // Happy path (comment null allowed): lock stats -> check dup -> save -> SQL recompute -> update stats
        RecipeEngagementStats statsRow = new RecipeEngagementStats(recipeId);
        when(statsRepository.findByRecipeIdForUpdate(recipeId)).thenReturn(Optional.of(statsRow));
        when(reviewRepository.findByRecipe_IdAndUser_IdAndDeletedAtIsNull(recipeId, reviewerId)).thenReturn(Optional.empty());
        Review persisted = new Review(publishedRecipe, reviewer, (short) 5, null);
        ReflectionTestUtils.setField(persisted, "id", UUID.randomUUID());
        when(reviewRepository.saveAndFlush(any(Review.class))).thenReturn(persisted);
        when(reviewRepository.computeVisibleMetrics(recipeId)).thenReturn(metrics(1L, 5L));
        when(reviewRepository.countVisibleByRating(recipeId)).thenReturn(List.of(bucket((short) 5, 1L)));

        RecipeReviewResponse created = reviewService.createReview(
                recipeId,
                reviewerId,
                new CreateRecipeReviewRequest(5, "   ")
        );
        assertThat(created.rating()).isEqualTo(5);
        assertThat(created.comment()).isNull();
        assertThat(created.summary().reviewCount()).isEqualTo(1);
        assertThat(created.summary().averageRating()).isEqualByComparingTo("5.00");

        InOrder order = inOrder(statsRepository, reviewRepository);
        order.verify(statsRepository).findByRecipeIdForUpdate(recipeId);
        order.verify(reviewRepository).saveAndFlush(any(Review.class));
        order.verify(reviewRepository).computeVisibleMetrics(recipeId);
        order.verify(statsRepository).updateReviewMetrics(recipeId, 1, 5L, new BigDecimal("5.00"));

        // Concurrent insert hitting DB unique index 23505 maps to 409 REVIEW_ALREADY_EXISTS
        SQLException pgDup = new SQLException("duplicate key value violates unique constraint \"uq_reviews_recipe_user_active\"", "23505");
        when(reviewRepository.saveAndFlush(any(Review.class)))
                .thenThrow(new DataIntegrityViolationException("dup", new ConstraintViolationException("dup", pgDup, "uq_reviews_recipe_user_active")));

        assertThatThrownBy(() -> reviewService.createReview(
                recipeId,
                reviewerId,
                new CreateRecipeReviewRequest(4, "Duplicate")
        ))
                .isInstanceOf(DuplicateResourceException.class)
                .hasFieldOrPropertyWithValue("errorCode", "REVIEW_ALREADY_EXISTS");
    }

    @Test
    void shouldRejectModerationHiddenUpdateOrDeleteAndStaleVersionConflict() {
        when(userRepository.findByIdAndDeletedAtIsNull(reviewerId)).thenReturn(Optional.of(reviewer));
        when(recipeRepository.findByIdAndDeletedAtIsNull(recipeId)).thenReturn(Optional.of(publishedRecipe));
        when(statsRepository.findByRecipeIdForUpdate(recipeId)).thenReturn(Optional.of(new RecipeEngagementStats(recipeId)));

        Review existing = new Review(publishedRecipe, reviewer, (short) 4, "Good");
        ReflectionTestUtils.setField(existing, "id", UUID.randomUUID());
        ReflectionTestUtils.setField(existing, "version", 2L);
        when(reviewRepository.findByRecipeIdAndUserIdAndDeletedAtIsNullForUpdate(recipeId, reviewerId))
                .thenReturn(Optional.of(existing));

        // Stale version -> 409 REVIEW_VERSION_CONFLICT
        assertThatThrownBy(() -> reviewService.updateMyReview(
                recipeId,
                reviewerId,
                new UpdateRecipeReviewRequest(5, "Updated", 1L)
        ))
                .isInstanceOf(ConflictException.class)
                .hasFieldOrPropertyWithValue("errorCode", "REVIEW_VERSION_CONFLICT");
        verify(reviewRepository, never()).saveAndFlush(any());

        // Hidden by moderation blocks both PUT and DELETE (422 REVIEW_HIDDEN_BY_MODERATION)
        existing.hideByModeration(author, "Policy violation", Instant.now());
        assertThatThrownBy(() -> reviewService.updateMyReview(
                recipeId,
                reviewerId,
                new UpdateRecipeReviewRequest(5, "Clean text", 2L)
        ))
                .isInstanceOf(UnprocessableEntityException.class)
                .hasFieldOrPropertyWithValue("errorCode", "REVIEW_HIDDEN_BY_MODERATION");

        assertThatThrownBy(() -> reviewService.deleteMyReview(recipeId, reviewerId))
                .isInstanceOf(UnprocessableEntityException.class)
                .hasFieldOrPropertyWithValue("errorCode", "REVIEW_HIDDEN_BY_MODERATION");
    }

    @Test
    void shouldSuppressHiddenMyReviewAndReturnZeroDistributionOnPublicRead() {
        when(recipeRepository.findByIdAndDeletedAtIsNull(recipeId)).thenReturn(Optional.of(publishedRecipe));
        when(statsRepository.findById(recipeId)).thenReturn(Optional.of(new RecipeEngagementStats(recipeId)));
        when(reviewRepository.findVisibleByRecipeId(eq(recipeId), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 10), 0));
        when(reviewRepository.countVisibleByRating(recipeId)).thenReturn(List.of());

        Review hiddenReview = new Review(publishedRecipe, reviewer, (short) 2, "Hidden text");
        hiddenReview.hideByModeration(author, "Abuse", Instant.now());
        when(reviewRepository.findByRecipe_IdAndUser_IdAndDeletedAtIsNull(recipeId, reviewerId))
                .thenReturn(Optional.of(hiddenReview));

        RecipeReviewListResponse response = reviewService.getRecipeReviews(recipeId, reviewerId, null, PageRequest.of(0, 10));
        assertThat(response.myReview()).isNull();
        assertThat(response.items()).isEmpty();
        assertThat(response.summary().distribution())
                .containsEntry("5", 0L)
                .containsEntry("1", 0L);

        // Soft-delete flows reconcile stats accurately on empty review set
        Review visibleReview = new Review(publishedRecipe, reviewer, (short) 5, "Great");
        when(userRepository.findByIdAndDeletedAtIsNull(reviewerId)).thenReturn(Optional.of(reviewer));
        when(statsRepository.findByRecipeIdForUpdate(recipeId)).thenReturn(Optional.of(new RecipeEngagementStats(recipeId)));
        when(reviewRepository.findByRecipeIdAndUserIdAndDeletedAtIsNullForUpdate(recipeId, reviewerId))
                .thenReturn(Optional.of(visibleReview));
        when(reviewRepository.saveAndFlush(visibleReview)).thenReturn(visibleReview);
        when(reviewRepository.computeVisibleMetrics(recipeId)).thenReturn(metrics(0L, 0L));

        RecipeReviewSummaryResponse deletedSummary = reviewService.deleteMyReview(recipeId, reviewerId);
        assertThat(visibleReview.isDeleted()).isTrue();
        assertThat(deletedSummary.reviewCount()).isZero();
        assertThat(deletedSummary.averageRating()).isEqualByComparingTo("0.00");

        // Reconcile balances both favorite count and review aggregates
        when(recipeRepository.findById(recipeId)).thenReturn(Optional.of(publishedRecipe));
        when(favoriteRepository.countByRecipe_Id(recipeId)).thenReturn(7L);
        when(reviewRepository.computeVisibleMetrics(recipeId)).thenReturn(metrics(2L, 9L));
        RecipeReviewSummaryResponse reconciled = reviewService.reconcileRecipeStats(recipeId);
        assertThat(reconciled.averageRating()).isEqualByComparingTo("4.50");
        verify(statsRepository).updateAllMetrics(recipeId, 7L, 2, 9L, new BigDecimal("4.50"));

        // Draft recipe returns 404 RECIPE_NOT_FOUND on public read
        publishedRecipe.setStatus(RecipeStatus.DRAFT);
        assertThatThrownBy(() -> reviewService.getRecipeReviews(recipeId, null, null, PageRequest.of(0, 10)))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasFieldOrPropertyWithValue("errorCode", "RECIPE_NOT_FOUND");
    }

    private static ReviewRepository.VisibleReviewMetricsProjection metrics(long count, long sum) {
        return new ReviewRepository.VisibleReviewMetricsProjection() {
            @Override
            public long getReviewCount() {
                return count;
            }

            @Override
            public long getRatingSum() {
                return sum;
            }
        };
    }

    private static ReviewRepository.RatingBucketProjection bucket(short rating, long count) {
        return new ReviewRepository.RatingBucketProjection() {
            @Override
            public short getRating() {
                return rating;
            }

            @Override
            public long getCount() {
                return count;
            }
        };
    }
}
