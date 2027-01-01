package com.cookly.recipe.service;

import com.cookly.recipe.dto.CookingModeResponse;
import com.cookly.recipe.dto.CreateRecipeRequest;
import com.cookly.recipe.dto.ImportRecipeUpsertCommand;
import com.cookly.recipe.dto.ModerationLogResponse;
import com.cookly.recipe.dto.RecipeDashboardStatistics;
import com.cookly.recipe.dto.RecipeDetailResponse;
import com.cookly.recipe.dto.RecipeSearchCriteria;
import com.cookly.recipe.dto.RecipeSummaryResponse;
import com.cookly.recipe.dto.RejectRecipeRequest;
import com.cookly.recipe.dto.SmartIngredientSearchRequest;
import com.cookly.recipe.dto.SmartIngredientSearchResult;
import com.cookly.recipe.dto.UpdateRecipeRequest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.UUID;

/**
 * Domain service boundary for recipe authoring, moderation lifecycle, public discovery,
 * Smart Ingredient Search, and Cooking Mode execution.
 */
public interface RecipeService {

    RecipeDetailResponse createUserRecipe(UUID currentUserId, CreateRecipeRequest request);

    RecipeDetailResponse createAdminRecipe(UUID adminUserId, CreateRecipeRequest request);

    RecipeDetailResponse updateUserRecipe(UUID recipeId, UUID currentUserId, UpdateRecipeRequest request);

    RecipeDetailResponse updateAdminRecipe(UUID recipeId, UUID adminUserId, UpdateRecipeRequest request);

    RecipeDetailResponse importCreateRecipe(UUID adminUserId, ImportRecipeUpsertCommand command);

    RecipeDetailResponse importUpdateRecipe(UUID recipeId, UUID adminUserId, Long expectedVersion, ImportRecipeUpsertCommand command);

    RecipeDetailResponse submitForReview(UUID recipeId, UUID currentUserId);

    RecipeDetailResponse publishRecipe(UUID recipeId, UUID adminUserId);

    RecipeDetailResponse publishRecipe(UUID recipeId, UUID adminUserId, String ifMatch);

    RecipeDetailResponse rejectRecipe(UUID recipeId, UUID adminUserId, RejectRecipeRequest request);

    RecipeDetailResponse rejectRecipe(UUID recipeId, UUID adminUserId, String ifMatch, RejectRecipeRequest request);

    RecipeDetailResponse archiveRecipe(UUID recipeId, UUID adminUserId);

    RecipeDetailResponse unarchiveRecipe(UUID recipeId, UUID adminUserId);

    RecipeDetailResponse restoreRecipe(UUID recipeId, UUID adminUserId);

    void softDeleteUserRecipe(UUID recipeId, UUID currentUserId);

    void softDeleteAdminRecipe(UUID recipeId, UUID adminUserId);

    RecipeDetailResponse getPublishedRecipeDetail(String slugOrId);

    default RecipeDetailResponse getPublishedRecipeDetail(String slugOrId, UUID viewerUserId) {
        return getPublishedRecipeDetail(slugOrId);
    }

    RecipeDetailResponse getUserRecipeDetail(UUID recipeId, UUID currentUserId);

    RecipeDetailResponse getAdminRecipeDetail(UUID recipeId);

    CookingModeResponse getCookingMode(UUID recipeId);

    Page<RecipeSummaryResponse> searchPublishedRecipes(RecipeSearchCriteria criteria, Pageable pageable);

    default Page<RecipeSummaryResponse> searchPublishedRecipes(
            RecipeSearchCriteria criteria,
            Pageable pageable,
            UUID viewerUserId
    ) {
        return searchPublishedRecipes(criteria, pageable);
    }

    Page<RecipeSummaryResponse> searchAdminRecipes(RecipeSearchCriteria criteria, Pageable pageable);

    Page<ModerationLogResponse> getModerationLogs(UUID recipeId, Pageable pageable);

    RecipeDashboardStatistics getAdminRecipeStatistics();

    List<RecipeSummaryResponse> getOldestPendingReviewRecipes(int limit);

    Page<SmartIngredientSearchResult> smartSearchPublishedRecipes(SmartIngredientSearchRequest request, Pageable pageable);

    default Page<SmartIngredientSearchResult> smartSearchPublishedRecipes(
            SmartIngredientSearchRequest request,
            Pageable pageable,
            UUID viewerUserId
    ) {
        return smartSearchPublishedRecipes(request, pageable);
    }
}
