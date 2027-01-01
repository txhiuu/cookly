package com.cookly.recipe.service;

import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.ResourceNotFoundException;
import com.cookly.common.exception.UnprocessableEntityException;
import com.cookly.ingredient.entity.Ingredient;
import com.cookly.ingredient.entity.IngredientGroup;
import com.cookly.recipe.dto.RecipeSummaryResponse;
import com.cookly.recipe.dto.TagResponse;
import com.cookly.recipe.entity.Recipe;
import com.cookly.recipe.entity.RecipeEngagementStats;
import com.cookly.recipe.entity.RecipeImage;
import com.cookly.recipe.entity.RecipeIngredient;
import com.cookly.recipe.entity.RecipeNutrition;
import com.cookly.recipe.entity.RecipeStatus;
import com.cookly.recipe.entity.RecipeTag;
import com.cookly.recipe.mapper.RecipeMapper;
import com.cookly.recipe.repository.RecipeEngagementStatsRepository;
import com.cookly.recipe.repository.RecipeImageRepository;
import com.cookly.recipe.repository.RecipeIngredientRepository;
import com.cookly.recipe.repository.RecipeNutritionRepository;
import com.cookly.recipe.repository.RecipeRepository;
import com.cookly.recipe.repository.RecipeTagRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Batch-hydrated read adapter implementing {@link PlannerRecipeReadPort} with O(1) SQL queries.
 */
@Component
public class RecipePlannerReadAdapter implements PlannerRecipeReadPort {

    private final RecipeRepository recipeRepository;
    private final RecipeImageRepository recipeImageRepository;
    private final RecipeNutritionRepository recipeNutritionRepository;
    private final RecipeTagRepository recipeTagRepository;
    private final RecipeEngagementStatsRepository recipeEngagementStatsRepository;
    private final RecipeIngredientRepository recipeIngredientRepository;
    private final RecipeMapper recipeMapper;
    private final RecipeViewerFavoritePort viewerFavoritePort;

    public RecipePlannerReadAdapter(
            RecipeRepository recipeRepository,
            RecipeImageRepository recipeImageRepository,
            RecipeNutritionRepository recipeNutritionRepository,
            RecipeTagRepository recipeTagRepository,
            RecipeEngagementStatsRepository recipeEngagementStatsRepository,
            RecipeIngredientRepository recipeIngredientRepository,
            RecipeMapper recipeMapper,
            ObjectProvider<RecipeViewerFavoritePort> viewerFavoritePortProvider
    ) {
        this.recipeRepository = recipeRepository;
        this.recipeImageRepository = recipeImageRepository;
        this.recipeNutritionRepository = recipeNutritionRepository;
        this.recipeTagRepository = recipeTagRepository;
        this.recipeEngagementStatsRepository = recipeEngagementStatsRepository;
        this.recipeIngredientRepository = recipeIngredientRepository;
        this.recipeMapper = recipeMapper;
        this.viewerFavoritePort = viewerFavoritePortProvider != null ? viewerFavoritePortProvider.getIfAvailable() : null;
    }

    @Override
    @Transactional(readOnly = true)
    public PlannerRecipeSnapshot requirePublishedRecipeForPlanning(UUID recipeId) {
        if (recipeId == null) {
            throw new BadRequestException("Recipe ID must not be null");
        }
        Recipe recipe = recipeRepository.findWithDetailsByIdAndDeletedAtIsNull(recipeId)
                .orElseThrow(() -> new ResourceNotFoundException("RECIPE_NOT_FOUND", "Recipe not found"));
        if (!recipe.isPublished()) {
            throw new UnprocessableEntityException(
                    "RECIPE_NOT_PUBLIC",
                    "Only published recipes can be added to a meal plan"
            );
        }
        Map<UUID, PlannerRecipeSnapshot> hydrated = hydrateSnapshots(List.of(recipe), null);
        return hydrated.get(recipe.getId());
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, PlannerRecipeSnapshot> loadHistoricalRecipeSnapshots(Collection<UUID> recipeIds, UUID viewerUserId) {
        if (recipeIds == null || recipeIds.isEmpty()) {
            return Map.of();
        }
        List<UUID> distinctIds = recipeIds.stream().distinct().toList();
        List<Recipe> recipes = recipeRepository.findAllWithDetailsByIdIn(distinctIds);
        return hydrateSnapshots(recipes, viewerUserId);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, List<PlannerRecipeIngredientLine>> loadIngredientLinesByRecipeId(Collection<UUID> recipeIds) {
        if (recipeIds == null || recipeIds.isEmpty()) {
            return Map.of();
        }
        List<UUID> distinctIds = recipeIds.stream().distinct().toList();
        List<RecipeIngredient> rawIngredients = recipeIngredientRepository.findAllWithIngredientByRecipeIdIn(distinctIds);

        Map<UUID, List<RecipeIngredient>> groupedRaw = new LinkedHashMap<>();
        for (RecipeIngredient item : rawIngredients) {
            groupedRaw.computeIfAbsent(item.getRecipe().getId(), ignored -> new ArrayList<>()).add(item);
        }

        Map<UUID, List<PlannerRecipeIngredientLine>> result = new LinkedHashMap<>();
        Comparator<RecipeIngredient> ordering = Comparator
                .comparingInt(RecipeIngredient::getSortOrder)
                .thenComparing(RecipeIngredient::getId, Comparator.nullsLast(Comparator.naturalOrder()));

        for (Map.Entry<UUID, List<RecipeIngredient>> entry : groupedRaw.entrySet()) {
            List<RecipeIngredient> sorted = new ArrayList<>(entry.getValue());
            sorted.sort(ordering);
            List<PlannerRecipeIngredientLine> lines = new ArrayList<>(sorted.size());
            for (RecipeIngredient ri : sorted) {
                Ingredient master = ri.getIngredient();
                lines.add(new PlannerRecipeIngredientLine(
                        master != null ? master.getId() : null,
                        master != null ? master.getName() : null,
                        master != null ? master.getNormalizedName() : null,
                        master != null && master.getIngredientGroup() != null
                                ? master.getIngredientGroup()
                                : IngredientGroup.OTHER.name(),
                        ri.getIngredientName(),
                        ri.getQuantity(),
                        ri.getUnit()
                ));
            }
            result.put(entry.getKey(), List.copyOf(lines));
        }
        return result;
    }

    private Map<UUID, PlannerRecipeSnapshot> hydrateSnapshots(List<Recipe> recipes, UUID viewerUserId) {
        if (recipes.isEmpty()) {
            return Map.of();
        }
        List<UUID> recipeIds = recipes.stream().map(Recipe::getId).toList();

        Map<UUID, List<RecipeImage>> imagesByRecipeId = new HashMap<>();
        for (RecipeImage image : recipeImageRepository.findAllByRecipeIdInOrderBySortOrderAsc(recipeIds)) {
            imagesByRecipeId.computeIfAbsent(image.getRecipe().getId(), ignored -> new ArrayList<>()).add(image);
        }

        Map<UUID, RecipeNutrition> nutritionByRecipeId = new HashMap<>();
        for (RecipeNutrition nutrition : recipeNutritionRepository.findAllByRecipeIdIn(recipeIds)) {
            nutritionByRecipeId.put(nutrition.getRecipeId(), nutrition);
        }

        Map<UUID, List<TagResponse>> tagsByRecipeId = new HashMap<>();
        for (RecipeTag recipeTag : recipeTagRepository.findAllWithTagByRecipeIdIn(recipeIds)) {
            tagsByRecipeId.computeIfAbsent(recipeTag.getId().getRecipeId(), ignored -> new ArrayList<>())
                    .add(recipeMapper.toTagResponse(recipeTag.getTag()));
        }

        Map<UUID, RecipeEngagementStats> statsByRecipeId = new HashMap<>();
        for (RecipeEngagementStats stats : recipeEngagementStatsRepository.findAllByRecipeIdIn(recipeIds)) {
            statsByRecipeId.put(stats.getRecipeId(), stats);
        }

        Set<UUID> favoritedIds = viewerUserId != null && viewerFavoritePort != null
                ? viewerFavoritePort.findFavoritedRecipeIds(viewerUserId, recipeIds)
                : Collections.emptySet();

        Map<UUID, PlannerRecipeSnapshot> snapshots = new LinkedHashMap<>();
        for (Recipe recipe : recipes) {
            UUID id = recipe.getId();
            boolean available = recipe.isPublished() && !recipe.isDeleted();
            String unavailableReason = resolveUnavailableReason(recipe, available);
            Boolean viewerFavorited = viewerUserId != null ? favoritedIds.contains(id) : null;
            RecipeSummaryResponse summary = recipeMapper.toSummaryResponse(
                    recipe,
                    recipe.getCategory(),
                    recipe.getAuthor(),
                    imagesByRecipeId.getOrDefault(id, List.of()),
                    nutritionByRecipeId.get(id),
                    tagsByRecipeId.getOrDefault(id, List.of()),
                    statsByRecipeId.get(id),
                    viewerFavorited
            );
            snapshots.put(id, new PlannerRecipeSnapshot(
                    id,
                    recipe.getTitle(),
                    recipe.getServings(),
                    available,
                    unavailableReason,
                    summary
            ));
        }
        return snapshots;
    }

    private static String resolveUnavailableReason(Recipe recipe, boolean available) {
        if (available) {
            return null;
        }
        if (recipe.isDeleted()) {
            return "RECIPE_DELETED";
        }
        if (recipe.getStatus() == RecipeStatus.ARCHIVED) {
            return "RECIPE_ARCHIVED";
        }
        return "RECIPE_NOT_PUBLISHED";
    }
}
