package com.cookly.interaction.service;

import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.ForbiddenException;
import com.cookly.common.exception.ResourceNotFoundException;
import com.cookly.common.exception.UnprocessableEntityException;
import com.cookly.common.util.PaginationUtils;
import com.cookly.interaction.dto.FavoriteRecipeItemResponse;
import com.cookly.interaction.dto.FavoriteToggleResponse;
import com.cookly.interaction.entity.Favorite;
import com.cookly.interaction.repository.FavoriteRepository;
import com.cookly.recipe.dto.RecipeSummaryResponse;
import com.cookly.recipe.dto.TagResponse;
import com.cookly.recipe.entity.Recipe;
import com.cookly.recipe.entity.RecipeEngagementStats;
import com.cookly.recipe.entity.RecipeImage;
import com.cookly.recipe.entity.RecipeNutrition;
import com.cookly.recipe.entity.RecipeTag;
import com.cookly.recipe.mapper.RecipeMapper;
import com.cookly.recipe.repository.RecipeEngagementStatsRepository;
import com.cookly.recipe.repository.RecipeImageRepository;
import com.cookly.recipe.repository.RecipeNutritionRepository;
import com.cookly.recipe.repository.RecipeRepository;
import com.cookly.recipe.repository.RecipeTagRepository;
import com.cookly.user.entity.User;
import com.cookly.user.repository.UserRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Transactional favorite service guaranteeing idempotency and decoupling bookmark counts
 * from {@code recipes.version} via atomic SQL updates on {@code recipe_engagement_stats}.
 */
@Service
public class FavoriteServiceImpl implements FavoriteService {

    private static final Sort DEFAULT_SORT = Sort.by(
            Sort.Order.desc("createdAt"),
            Sort.Order.asc("id")
    );
    private static final Set<String> ALLOWED_SORTS = Set.of("createdAt", "id");

    private final FavoriteRepository favoriteRepository;
    private final RecipeRepository recipeRepository;
    private final RecipeEngagementStatsRepository recipeEngagementStatsRepository;
    private final RecipeImageRepository recipeImageRepository;
    private final RecipeNutritionRepository recipeNutritionRepository;
    private final RecipeTagRepository recipeTagRepository;
    private final RecipeMapper recipeMapper;
    private final UserRepository userRepository;

    public FavoriteServiceImpl(
            FavoriteRepository favoriteRepository,
            RecipeRepository recipeRepository,
            RecipeEngagementStatsRepository recipeEngagementStatsRepository,
            RecipeImageRepository recipeImageRepository,
            RecipeNutritionRepository recipeNutritionRepository,
            RecipeTagRepository recipeTagRepository,
            RecipeMapper recipeMapper,
            UserRepository userRepository
    ) {
        this.favoriteRepository = favoriteRepository;
        this.recipeRepository = recipeRepository;
        this.recipeEngagementStatsRepository = recipeEngagementStatsRepository;
        this.recipeImageRepository = recipeImageRepository;
        this.recipeNutritionRepository = recipeNutritionRepository;
        this.recipeTagRepository = recipeTagRepository;
        this.recipeMapper = recipeMapper;
        this.userRepository = userRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public Page<FavoriteRecipeItemResponse> listFavorites(UUID userId, boolean includeUnavailable, Pageable pageable) {
        requireActiveUser(userId);
        Pageable normalizedPageable = PaginationUtils.normalizePageable(pageable, DEFAULT_SORT, ALLOWED_SORTS, "favorite");
        Page<Favorite> favoritePage = favoriteRepository.findPageWithRecipeDetails(
                userId,
                includeUnavailable,
                normalizedPageable
        );
        if (favoritePage.isEmpty()) {
            return new PageImpl<>(List.of(), normalizedPageable, favoritePage.getTotalElements());
        }

        List<Favorite> favorites = favoritePage.getContent();
        List<UUID> recipeIds = favorites.stream().map(f -> f.getRecipe().getId()).distinct().toList();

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

        List<FavoriteRecipeItemResponse> items = new ArrayList<>(favorites.size());
        for (Favorite favorite : favorites) {
            Recipe recipe = favorite.getRecipe();
            UUID recipeId = recipe.getId();
            boolean available = recipe.isPublished() && !recipe.isDeleted();
            RecipeSummaryResponse summary = recipeMapper.toSummaryResponse(
                    recipe,
                    recipe.getCategory(),
                    recipe.getAuthor(),
                    imagesByRecipeId.getOrDefault(recipeId, List.of()),
                    nutritionByRecipeId.get(recipeId),
                    tagsByRecipeId.getOrDefault(recipeId, List.of()),
                    statsByRecipeId.get(recipeId),
                    Boolean.TRUE
            );
            items.add(new FavoriteRecipeItemResponse(
                    favorite.getId(),
                    favorite.getCreatedAt(),
                    available,
                    summary
            ));
        }
        return new PageImpl<>(items, normalizedPageable, favoritePage.getTotalElements());
    }

    @Override
    @Transactional
    public FavoriteToggleResponse addFavorite(UUID userId, UUID recipeId) {
        if (recipeId == null) {
            throw new BadRequestException("Recipe ID must not be null");
        }
        requireActiveUser(userId);

        Recipe recipe = recipeRepository.findById(recipeId)
                .orElseThrow(() -> new ResourceNotFoundException("RECIPE_NOT_FOUND", "Recipe not found"));
        if (recipe.isDeleted()) {
            throw new ResourceNotFoundException("RECIPE_NOT_FOUND", "Recipe not found");
        }
        if (!recipe.isPublished()) {
            throw new UnprocessableEntityException(
                    "RECIPE_NOT_PUBLIC",
                    "Only published recipes can be added to favorites"
            );
        }

        recipeEngagementStatsRepository.initializeIfAbsent(recipeId);
        int insertedRows = favoriteRepository.insertIgnoreDuplicate(userId, recipeId);
        long updatedCount = insertedRows > 0
                ? recipeEngagementStatsRepository.applyFavoriteDeltaAndReturnCount(recipeId, 1L).orElse(1L)
                : recipeEngagementStatsRepository.findFavoriteCountByRecipeId(recipeId).orElse(0L);

        return new FavoriteToggleResponse(recipeId, true, updatedCount);
    }

    @Override
    @Transactional
    public FavoriteToggleResponse removeFavorite(UUID userId, UUID recipeId) {
        if (recipeId == null) {
            throw new BadRequestException("Recipe ID must not be null");
        }
        requireActiveUser(userId);

        int deletedRows = favoriteRepository.deleteByUserIdAndRecipeId(userId, recipeId);
        long updatedCount = deletedRows > 0
                ? recipeEngagementStatsRepository.applyFavoriteDeltaAndReturnCount(recipeId, -deletedRows).orElse(0L)
                : recipeEngagementStatsRepository.findFavoriteCountByRecipeId(recipeId).orElse(0L);

        return new FavoriteToggleResponse(recipeId, false, updatedCount);
    }

    private void requireActiveUser(UUID userId) {
        if (userId == null) {
            throw new BadRequestException("User ID must not be null");
        }
        User user = userRepository.findByIdAndDeletedAtIsNull(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        if (!user.isActive()) {
            throw new ForbiddenException("Account is not active");
        }
    }
}
