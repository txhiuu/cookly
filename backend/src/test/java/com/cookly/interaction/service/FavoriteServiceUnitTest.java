package com.cookly.interaction.service;

import com.cookly.common.exception.ResourceNotFoundException;
import com.cookly.common.exception.UnprocessableEntityException;
import com.cookly.interaction.dto.FavoriteToggleResponse;
import com.cookly.interaction.repository.FavoriteRepository;
import com.cookly.recipe.entity.Recipe;
import com.cookly.recipe.entity.RecipeDifficulty;
import com.cookly.recipe.entity.RecipeSourceType;
import com.cookly.recipe.entity.RecipeStatus;
import com.cookly.recipe.mapper.RecipeMapper;
import com.cookly.recipe.repository.RecipeEngagementStatsRepository;
import com.cookly.recipe.repository.RecipeImageRepository;
import com.cookly.recipe.repository.RecipeNutritionRepository;
import com.cookly.recipe.repository.RecipeRepository;
import com.cookly.recipe.repository.RecipeTagRepository;
import com.cookly.category.entity.Category;
import com.cookly.user.entity.User;
import com.cookly.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FavoriteServiceUnitTest {

    @Mock
    private FavoriteRepository favoriteRepository;
    @Mock
    private RecipeRepository recipeRepository;
    @Mock
    private RecipeEngagementStatsRepository statsRepository;
    @Mock
    private RecipeImageRepository imageRepository;
    @Mock
    private RecipeNutritionRepository nutritionRepository;
    @Mock
    private RecipeTagRepository tagRepository;
    @Mock
    private RecipeMapper recipeMapper;
    @Mock
    private UserRepository userRepository;

    private FavoriteServiceImpl favoriteService;

    @BeforeEach
    void setUp() {
        favoriteService = new FavoriteServiceImpl(
                favoriteRepository,
                recipeRepository,
                statsRepository,
                imageRepository,
                nutritionRepository,
                tagRepository,
                recipeMapper,
                userRepository
        );
    }

    @Test
    void shouldAddAndRemoveFavoritesIdempotentlyWithoutTouchingNonPublishedOrDeletedRecipes() {
        UUID userId = UUID.randomUUID();
        UUID publishedId = UUID.randomUUID();
        UUID draftId = UUID.randomUUID();
        UUID deletedId = UUID.randomUUID();

        User activeUser = new User("chef@cookly.vn", "chef_an", "$2a$10$hash", "Chef An");
        ReflectionTestUtils.setField(activeUser, "id", userId);
        when(userRepository.findByIdAndDeletedAtIsNull(userId)).thenReturn(Optional.of(activeUser));

        Category category = new Category("CAT", "Món nước", "mon-nuoc", null, null, null, 0, true);
        Recipe published = new Recipe("R-1", "Phở", "pho", category, activeUser, RecipeDifficulty.EASY, 10, 20, 2, RecipeSourceType.MANUAL);
        published.setStatus(RecipeStatus.PUBLISHED);
        Recipe draft = new Recipe("R-2", "Bún", "bun", category, activeUser, RecipeDifficulty.EASY, 10, 20, 2, RecipeSourceType.MANUAL);
        draft.setStatus(RecipeStatus.DRAFT);
        Recipe deleted = new Recipe("R-3", "Miến", "mien", category, activeUser, RecipeDifficulty.EASY, 10, 20, 2, RecipeSourceType.MANUAL);
        deleted.setStatus(RecipeStatus.PUBLISHED);
        deleted.softDelete(Instant.now());

        when(recipeRepository.findById(publishedId)).thenReturn(Optional.of(published));
        when(recipeRepository.findById(draftId)).thenReturn(Optional.of(draft));
        when(recipeRepository.findById(deletedId)).thenReturn(Optional.of(deleted));

        // Unpublished recipe -> 422 RECIPE_NOT_PUBLIC
        assertThatThrownBy(() -> favoriteService.addFavorite(userId, draftId))
                .isInstanceOf(UnprocessableEntityException.class)
                .hasFieldOrPropertyWithValue("errorCode", "RECIPE_NOT_PUBLIC");

        // Soft-deleted recipe -> 404 RECIPE_NOT_FOUND
        assertThatThrownBy(() -> favoriteService.addFavorite(userId, deletedId))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasFieldOrPropertyWithValue("errorCode", "RECIPE_NOT_FOUND");

        // First insert increments count
        when(favoriteRepository.insertIgnoreDuplicate(userId, publishedId)).thenReturn(1);
        when(statsRepository.applyFavoriteDeltaAndReturnCount(publishedId, 1L)).thenReturn(Optional.of(1L));
        FavoriteToggleResponse first = favoriteService.addFavorite(userId, publishedId);
        assertThat(first.favorited()).isTrue();
        assertThat(first.favoriteCount()).isEqualTo(1L);

        // Repeat insert -> 0 rows inserted -> no increment
        when(favoriteRepository.insertIgnoreDuplicate(userId, publishedId)).thenReturn(0);
        when(statsRepository.findFavoriteCountByRecipeId(publishedId)).thenReturn(Optional.of(1L));
        FavoriteToggleResponse duplicate = favoriteService.addFavorite(userId, publishedId);
        assertThat(duplicate.favorited()).isTrue();
        assertThat(duplicate.favoriteCount()).isEqualTo(1L);
        verify(statsRepository, never()).applyFavoriteDeltaAndReturnCount(publishedId, 0L);

        // Delete existing favorite -> decrements count
        when(favoriteRepository.deleteByUserIdAndRecipeId(userId, publishedId)).thenReturn(1);
        when(statsRepository.applyFavoriteDeltaAndReturnCount(publishedId, -1L)).thenReturn(Optional.of(0L));
        FavoriteToggleResponse removed = favoriteService.removeFavorite(userId, publishedId);
        assertThat(removed.favorited()).isFalse();
        assertThat(removed.favoriteCount()).isZero();

        // Repeat delete -> 0 rows deleted -> idempotent 0
        when(favoriteRepository.deleteByUserIdAndRecipeId(userId, publishedId)).thenReturn(0);
        when(statsRepository.findFavoriteCountByRecipeId(publishedId)).thenReturn(Optional.of(0L));
        FavoriteToggleResponse duplicateRemove = favoriteService.removeFavorite(userId, publishedId);
        assertThat(duplicateRemove.favorited()).isFalse();
        assertThat(duplicateRemove.favoriteCount()).isZero();
    }
}
