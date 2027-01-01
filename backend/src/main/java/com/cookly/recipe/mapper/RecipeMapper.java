package com.cookly.recipe.mapper;

import com.cookly.category.entity.Category;
import com.cookly.category.mapper.CategoryMapper;
import com.cookly.common.util.NormalizationUtils;
import com.cookly.recipe.dto.CookingModeResponse;
import com.cookly.recipe.dto.CookingStepResponse;
import com.cookly.recipe.dto.ModerationLogResponse;
import com.cookly.recipe.dto.RecipeDetailResponse;
import com.cookly.recipe.dto.RecipeImageResponse;
import com.cookly.recipe.dto.RecipeIngredientResponse;
import com.cookly.recipe.dto.RecipeNutritionResponse;
import com.cookly.recipe.dto.RecipeSummaryResponse;
import com.cookly.recipe.dto.TagResponse;
import com.cookly.recipe.entity.CookingStep;
import com.cookly.recipe.entity.ModerationLog;
import com.cookly.recipe.entity.Recipe;
import com.cookly.recipe.entity.RecipeEngagementStats;
import com.cookly.recipe.entity.RecipeImage;
import com.cookly.recipe.entity.RecipeImageType;
import com.cookly.recipe.entity.RecipeIngredient;
import com.cookly.recipe.entity.RecipeNutrition;
import com.cookly.recipe.entity.RecipeTag;
import com.cookly.recipe.entity.Tag;
import com.cookly.user.entity.User;
import com.cookly.user.mapper.UserMapper;
import org.hibernate.Hibernate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Maps {@link Recipe} aggregate entities and hydrated projections to immutable API DTOs
 * without leaking soft-delete markers, private user fields, or triggering implicit lazy loads.
 */
@Component
public class RecipeMapper {

    private static final Comparator<RecipeIngredient> INGREDIENT_ORDER =
            Comparator.comparingInt(RecipeIngredient::getSortOrder)
                    .thenComparing(RecipeIngredient::getIngredientName, String.CASE_INSENSITIVE_ORDER);

    private static final Comparator<CookingStep> STEP_ORDER =
            Comparator.comparingInt(CookingStep::getStepNumber);

    private static final Comparator<RecipeImage> IMAGE_ORDER =
            Comparator.comparingInt(RecipeImage::getSortOrder)
                    .thenComparing(RecipeImage::getCloudinaryPublicId, String.CASE_INSENSITIVE_ORDER);

    private final CategoryMapper categoryMapper;
    private final UserMapper userMapper;

    public RecipeMapper(CategoryMapper categoryMapper, UserMapper userMapper) {
        this.categoryMapper = categoryMapper;
        this.userMapper = userMapper;
    }

    public RecipeIngredientResponse toIngredientResponse(RecipeIngredient entity) {
        UUID ingredientId = entity.getIngredient() != null ? entity.getIngredient().getId() : null;
        return new RecipeIngredientResponse(
                entity.getId(),
                ingredientId,
                entity.getIngredientName(),
                entity.getGroupName(),
                entity.getQuantity(),
                entity.getUnit(),
                entity.getPreparationNote(),
                entity.isOptional(),
                entity.getSortOrder()
        );
    }

    public CookingStepResponse toCookingStepResponse(CookingStep entity) {
        return new CookingStepResponse(
                entity.getId(),
                entity.getStepNumber(),
                entity.getTitle(),
                entity.getInstruction(),
                entity.getDurationSeconds(),
                entity.getTip()
        );
    }

    public RecipeImageResponse toImageResponse(RecipeImage entity, Map<UUID, Integer> stepNumberById) {
        CookingStep step = entity.getCookingStep();
        UUID cookingStepId = step != null ? step.getId() : null;
        Integer stepNumber = null;
        if (cookingStepId != null) {
            if (stepNumberById != null && stepNumberById.containsKey(cookingStepId)) {
                stepNumber = stepNumberById.get(cookingStepId);
            } else if (Hibernate.isInitialized(step)) {
                stepNumber = step.getStepNumber();
            }
        }
        return new RecipeImageResponse(
                entity.getId(),
                entity.getImageType(),
                cookingStepId,
                stepNumber,
                entity.getCloudinaryPublicId(),
                NormalizationUtils.safeHttpUrlOrNull(entity.getImageUrl()),
                entity.getAltText(),
                entity.isPrimary(),
                entity.getSortOrder()
        );
    }

    public RecipeImageResponse toImageResponse(RecipeImage entity) {
        return toImageResponse(entity, null);
    }

    public RecipeNutritionResponse toNutritionResponse(RecipeNutrition entity) {
        if (entity == null) {
            return null;
        }
        return new RecipeNutritionResponse(
                entity.getCalories(),
                entity.getProteinG(),
                entity.getCarbsG(),
                entity.getFatG(),
                entity.getFiberG(),
                entity.getSugarG(),
                entity.getSodiumMg(),
                entity.getServingUnit()
        );
    }

    public TagResponse toTagResponse(Tag tag) {
        return new TagResponse(tag.getId(), tag.getName(), tag.getSlug());
    }

    public List<TagResponse> toTagResponses(Collection<RecipeTag> recipeTags) {
        if (recipeTags == null || recipeTags.isEmpty()) {
            return List.of();
        }
        return recipeTags.stream()
                .map(RecipeTag::getTag)
                .sorted(Comparator.comparing(Tag::getName, String.CASE_INSENSITIVE_ORDER))
                .map(this::toTagResponse)
                .toList();
    }

    public String resolveCoverImageUrl(Collection<RecipeImage> images) {
        if (images == null || images.isEmpty()) {
            return null;
        }
        return images.stream()
                .filter(RecipeImage::isPrimary)
                .sorted(IMAGE_ORDER)
                .map(RecipeImage::getImageUrl)
                .map(NormalizationUtils::safeHttpUrlOrNull)
                .filter(url -> url != null)
                .findFirst()
                .orElseGet(() -> images.stream()
                        .filter(image -> image.getImageType() == RecipeImageType.COVER)
                        .sorted(IMAGE_ORDER)
                        .map(RecipeImage::getImageUrl)
                        .map(NormalizationUtils::safeHttpUrlOrNull)
                        .filter(url -> url != null)
                        .findFirst()
                        .orElseGet(() -> images.stream()
                                .sorted(IMAGE_ORDER)
                                .map(RecipeImage::getImageUrl)
                                .map(NormalizationUtils::safeHttpUrlOrNull)
                                .filter(url -> url != null)
                                .findFirst()
                                .orElse(null)));
    }

    public RecipeSummaryResponse toSummaryResponse(
            Recipe recipe,
            Category category,
            User author,
            Collection<RecipeImage> images,
            RecipeNutrition nutrition,
            List<TagResponse> tags
    ) {
        return toSummaryResponse(recipe, category, author, images, nutrition, tags, null, null);
    }

    public RecipeSummaryResponse toSummaryResponse(
            Recipe recipe,
            Category category,
            User author,
            Collection<RecipeImage> images,
            RecipeNutrition nutrition,
            List<TagResponse> tags,
            RecipeEngagementStats engagementStats,
            Boolean viewerFavorited
    ) {
        int totalTimeMinutes = recipe.getPrepTimeMinutes() + recipe.getCookTimeMinutes();
        long favoriteCount = engagementStats != null ? engagementStats.getFavoriteCount() : 0L;
        BigDecimal averageRating = engagementStats != null && engagementStats.getAverageRating() != null
                ? engagementStats.getAverageRating()
                : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        int reviewCount = engagementStats != null ? engagementStats.getReviewCount() : 0;
        return new RecipeSummaryResponse(
                recipe.getId(),
                recipe.getRecipeCode(),
                recipe.getTitle(),
                recipe.getSlug(),
                recipe.getSummary(),
                category != null ? categoryMapper.toSummaryResponse(category) : null,
                author != null ? userMapper.toSummaryResponse(author) : null,
                recipe.getDifficulty(),
                recipe.getPrepTimeMinutes(),
                recipe.getCookTimeMinutes(),
                totalTimeMinutes,
                recipe.getServings(),
                recipe.getStatus(),
                recipe.getSourceType(),
                resolveCoverImageUrl(images),
                nutrition != null ? nutrition.getCalories() : null,
                tags == null ? List.of() : List.copyOf(tags),
                recipe.getPublishedAt(),
                recipe.getArchivedAt(),
                recipe.getCreatedAt(),
                recipe.getUpdatedAt(),
                recipe.getVersion(),
                recipe.isDeleted(),
                favoriteCount,
                averageRating,
                reviewCount,
                viewerFavorited
        );
    }

    public RecipeDetailResponse toDetailResponse(
            Recipe recipe,
            Category category,
            User author,
            User reviewedBy,
            Collection<RecipeIngredient> ingredients,
            Collection<CookingStep> steps,
            Collection<RecipeImage> images,
            RecipeNutrition nutrition,
            List<TagResponse> tags,
            boolean includeModerationMetadata
    ) {
        return toDetailResponse(
                recipe,
                category,
                author,
                reviewedBy,
                ingredients,
                steps,
                images,
                nutrition,
                tags,
                includeModerationMetadata,
                null,
                null
        );
    }

    public RecipeDetailResponse toDetailResponse(
            Recipe recipe,
            Category category,
            User author,
            User reviewedBy,
            Collection<RecipeIngredient> ingredients,
            Collection<CookingStep> steps,
            Collection<RecipeImage> images,
            RecipeNutrition nutrition,
            List<TagResponse> tags,
            boolean includeModerationMetadata,
            RecipeEngagementStats engagementStats,
            Boolean viewerFavorited
    ) {
        List<CookingStep> sortedSteps = steps == null ? List.of() : steps.stream().sorted(STEP_ORDER).toList();
        Map<UUID, Integer> stepNumberById = buildStepNumberIndex(sortedSteps);

        List<RecipeIngredientResponse> ingredientResponses = ingredients == null
                ? List.of()
                : ingredients.stream()
                        .sorted(INGREDIENT_ORDER)
                        .map(this::toIngredientResponse)
                        .toList();

        List<CookingStepResponse> stepResponses = sortedSteps.stream()
                .map(this::toCookingStepResponse)
                .toList();

        List<RecipeImageResponse> imageResponses = images == null
                ? List.of()
                : images.stream()
                        .sorted(IMAGE_ORDER)
                        .map(image -> toImageResponse(image, stepNumberById))
                        .toList();

        int totalTimeMinutes = recipe.getPrepTimeMinutes() + recipe.getCookTimeMinutes();
        long favoriteCount = engagementStats != null ? engagementStats.getFavoriteCount() : 0L;
        BigDecimal averageRating = engagementStats != null && engagementStats.getAverageRating() != null
                ? engagementStats.getAverageRating()
                : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        int reviewCount = engagementStats != null ? engagementStats.getReviewCount() : 0;
        return new RecipeDetailResponse(
                recipe.getId(),
                recipe.getRecipeCode(),
                recipe.getTitle(),
                recipe.getSlug(),
                recipe.getSummary(),
                recipe.getDescription(),
                category != null ? categoryMapper.toSummaryResponse(category) : null,
                author != null ? userMapper.toSummaryResponse(author) : null,
                recipe.getDifficulty(),
                recipe.getPrepTimeMinutes(),
                recipe.getCookTimeMinutes(),
                totalTimeMinutes,
                recipe.getServings(),
                recipe.getStatus(),
                recipe.getSourceType(),
                includeModerationMetadata && reviewedBy != null ? userMapper.toSummaryResponse(reviewedBy) : null,
                includeModerationMetadata ? recipe.getReviewedAt() : null,
                includeModerationMetadata ? recipe.getRejectionReason() : null,
                recipe.getPublishedAt(),
                includeModerationMetadata ? recipe.getArchivedAt() : null,
                recipe.getCreatedAt(),
                recipe.getUpdatedAt(),
                recipe.getVersion(),
                ingredientResponses,
                stepResponses,
                imageResponses,
                toNutritionResponse(nutrition),
                tags == null ? List.of() : List.copyOf(tags),
                favoriteCount,
                averageRating,
                reviewCount,
                viewerFavorited
        );
    }

    public ModerationLogResponse toModerationLogResponse(ModerationLog entry, User actor) {
        return new ModerationLogResponse(
                entry.getId(),
                entry.getRecipe().getId(),
                actor != null ? userMapper.toSummaryResponse(actor) : null,
                entry.getAction(),
                entry.getFromStatus(),
                entry.getToStatus(),
                entry.getReason(),
                entry.getCreatedAt()
        );
    }

    public CookingModeResponse toCookingModeResponse(
            Recipe recipe,
            Collection<RecipeIngredient> ingredients,
            Collection<CookingStep> steps,
            Collection<RecipeImage> images
    ) {
        List<CookingStep> sortedSteps = steps == null ? List.of() : steps.stream().sorted(STEP_ORDER).toList();
        Map<UUID, Integer> stepNumberById = buildStepNumberIndex(sortedSteps);
        Map<UUID, List<RecipeImageResponse>> imagesByStepId = new HashMap<>();

        if (images != null) {
            images.stream()
                    .filter(image -> image.getImageType() == RecipeImageType.STEP && image.getCookingStep() != null)
                    .sorted(IMAGE_ORDER)
                    .forEach(image -> imagesByStepId
                            .computeIfAbsent(image.getCookingStep().getId(), ignored -> new java.util.ArrayList<>())
                            .add(toImageResponse(image, stepNumberById)));
        }

        List<RecipeIngredientResponse> ingredientResponses = ingredients == null
                ? List.of()
                : ingredients.stream()
                        .sorted(INGREDIENT_ORDER)
                        .map(this::toIngredientResponse)
                        .toList();

        List<CookingModeResponse.Step> cookingSteps = sortedSteps.stream()
                .map(step -> new CookingModeResponse.Step(
                        step.getId(),
                        step.getStepNumber(),
                        step.getTitle(),
                        step.getInstruction(),
                        step.getDurationSeconds(),
                        step.getTip(),
                        List.copyOf(imagesByStepId.getOrDefault(step.getId(), List.of()))
                ))
                .toList();

        return new CookingModeResponse(
                recipe.getId(),
                recipe.getRecipeCode(),
                recipe.getTitle(),
                recipe.getSlug(),
                recipe.getPrepTimeMinutes(),
                recipe.getCookTimeMinutes(),
                recipe.getPrepTimeMinutes() + recipe.getCookTimeMinutes(),
                recipe.getServings(),
                resolveCoverImageUrl(images),
                ingredientResponses,
                cookingSteps
        );
    }

    private static Map<UUID, Integer> buildStepNumberIndex(List<CookingStep> steps) {
        Map<UUID, Integer> stepNumberById = new HashMap<>();
        for (CookingStep step : steps) {
            if (step.getId() != null) {
                stepNumberById.put(step.getId(), step.getStepNumber());
            }
        }
        return stepNumberById;
    }
}
