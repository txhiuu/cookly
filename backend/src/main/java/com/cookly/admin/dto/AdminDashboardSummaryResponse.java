package com.cookly.admin.dto;

import com.cookly.recipe.dto.RecipeSummaryResponse;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * Aggregated Admin Dashboard metrics and oldest moderation review queue snapshot.
 */
public record AdminDashboardSummaryResponse(
        RecipeStats recipes,
        UserStats users,
        CatalogStats catalog,
        MediaStats media,
        List<RecipeSummaryResponse> pendingReviewQueue
) {

    public record RecipeStats(
            long totalNonDeleted,
            long draft,
            long pendingReview,
            long published,
            long rejected,
            long archived,
            long softDeleted,
            RecipeSourceStats bySource
    ) {
    }

    public record RecipeSourceStats(
            @Schema(description = "Non-deleted recipes with sourceType=MANUAL")
            long manual,
            @Schema(description = "Non-deleted recipes with sourceType=IMPORT")
            long imported,
            @Schema(description = "Non-deleted recipes with sourceType=USER_SUBMISSION")
            long userSubmission
    ) {
    }

    public record UserStats(
            long total,
            long active,
            long locked,
            long disabled,
            long emailVerified,
            long activeAdmins
    ) {
    }

    public record CatalogStats(
            long totalCategories,
            long activeCategories,
            long inactiveCategories,
            long totalIngredients,
            long activeIngredients,
            long inactiveIngredients
    ) {
    }

    public record MediaStats(
            long totalAssets,
            long uploadPending,
            long staged,
            long attached,
            long deletePending,
            long deleted,
            long deleteFailed
    ) {
    }
}
