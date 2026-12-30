package com.cookly.admin.service;

import com.cookly.admin.dto.AdminDashboardSummaryResponse;
import com.cookly.category.dto.CategoryDashboardStatistics;
import com.cookly.category.service.CategoryService;
import com.cookly.ingredient.dto.IngredientDashboardStatistics;
import com.cookly.ingredient.service.IngredientService;
import com.cookly.media.dto.MediaDashboardStatistics;
import com.cookly.media.service.MediaAssetStatsService;
import com.cookly.recipe.dto.RecipeDashboardStatistics;
import com.cookly.recipe.dto.RecipeSummaryResponse;
import com.cookly.recipe.service.RecipeService;
import com.cookly.user.dto.UserDashboardStatistics;
import com.cookly.user.service.UserService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Read-only orchestrator gathering bounded aggregate metrics across Cookly domain modules
 * within a single consistent read-only transaction.
 */
@Service
public class AdminDashboardServiceImpl implements AdminDashboardService {

    private static final int MIN_QUEUE_LIMIT = 1;
    private static final int MAX_QUEUE_LIMIT = 20;

    private final RecipeService recipeService;
    private final UserService userService;
    private final CategoryService categoryService;
    private final IngredientService ingredientService;
    private final MediaAssetStatsService mediaAssetStatsService;

    public AdminDashboardServiceImpl(
            RecipeService recipeService,
            UserService userService,
            CategoryService categoryService,
            IngredientService ingredientService,
            MediaAssetStatsService mediaAssetStatsService
    ) {
        this.recipeService = recipeService;
        this.userService = userService;
        this.categoryService = categoryService;
        this.ingredientService = ingredientService;
        this.mediaAssetStatsService = mediaAssetStatsService;
    }

    @Override
    @Transactional(readOnly = true)
    public AdminDashboardSummaryResponse getSummary(int queueLimit) {
        int clampedLimit = Math.max(MIN_QUEUE_LIMIT, Math.min(queueLimit, MAX_QUEUE_LIMIT));

        RecipeDashboardStatistics recipeStats = recipeService.getAdminRecipeStatistics();
        UserDashboardStatistics userStats = userService.getAdminUserStatistics();
        CategoryDashboardStatistics categoryStats = categoryService.getAdminCategoryStatistics();
        IngredientDashboardStatistics ingredientStats = ingredientService.getAdminIngredientStatistics();
        MediaDashboardStatistics mediaStats = mediaAssetStatsService.getAdminMediaStatistics();
        List<RecipeSummaryResponse> pendingReviewQueue = recipeService.getOldestPendingReviewRecipes(clampedLimit);

        long totalNonDeletedRecipes = recipeStats.draftCount()
                + recipeStats.pendingReviewCount()
                + recipeStats.publishedCount()
                + recipeStats.rejectedCount()
                + recipeStats.archivedCount();

        return new AdminDashboardSummaryResponse(
                new AdminDashboardSummaryResponse.RecipeStats(
                        totalNonDeletedRecipes,
                        recipeStats.draftCount(),
                        recipeStats.pendingReviewCount(),
                        recipeStats.publishedCount(),
                        recipeStats.rejectedCount(),
                        recipeStats.archivedCount(),
                        recipeStats.deletedCount(),
                        new AdminDashboardSummaryResponse.RecipeSourceStats(
                                recipeStats.manualCount(),
                                recipeStats.importCount(),
                                recipeStats.userSubmissionCount()
                        )
                ),
                new AdminDashboardSummaryResponse.UserStats(
                        userStats.totalUsers(),
                        userStats.activeUsers(),
                        userStats.lockedUsers(),
                        userStats.disabledUsers(),
                        userStats.emailVerifiedUsers(),
                        userStats.activeAdmins()
                ),
                new AdminDashboardSummaryResponse.CatalogStats(
                        categoryStats.totalCategories(),
                        categoryStats.activeCategories(),
                        categoryStats.inactiveCategories(),
                        ingredientStats.totalIngredients(),
                        ingredientStats.activeIngredients(),
                        ingredientStats.inactiveIngredients()
                ),
                new AdminDashboardSummaryResponse.MediaStats(
                        mediaStats.totalAssets(),
                        mediaStats.uploadPending(),
                        mediaStats.staged(),
                        mediaStats.attached(),
                        mediaStats.deletePending(),
                        mediaStats.deleted(),
                        mediaStats.deleteFailed()
                ),
                pendingReviewQueue
        );
    }
}
