package com.cookly.interaction.service;

import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.ForbiddenException;
import com.cookly.common.exception.ResourceNotFoundException;
import com.cookly.common.exception.UnprocessableEntityException;
import com.cookly.common.util.NormalizationUtils;
import com.cookly.recipe.entity.Recipe;
import com.cookly.recipe.repository.RecipeRepository;
import com.cookly.user.entity.User;
import com.cookly.user.repository.UserRepository;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Shared boundary validation helpers for the interaction module: active principal resolution,
 * published-recipe enforcement, plain-text XSS sanitization, and deterministic sorting.
 */
@Component
public class InteractionTargetSupport {

    private final UserRepository userRepository;
    private final RecipeRepository recipeRepository;

    public InteractionTargetSupport(UserRepository userRepository, RecipeRepository recipeRepository) {
        this.userRepository = userRepository;
        this.recipeRepository = recipeRepository;
    }

    public User requireActiveUser(UUID userId) {
        if (userId == null) {
            throw new BadRequestException("User ID must not be null");
        }
        User user = userRepository.findByIdAndDeletedAtIsNull(userId)
                .orElseThrow(() -> new ResourceNotFoundException("USER_NOT_FOUND", "User not found"));
        if (!user.isActive()) {
            throw new ForbiddenException("Account is not active");
        }
        return user;
    }

    public Recipe requireNonDeletedRecipe(UUID recipeId) {
        if (recipeId == null) {
            throw new BadRequestException("Recipe ID must not be null");
        }
        return recipeRepository.findByIdAndDeletedAtIsNull(recipeId)
                .orElseThrow(() -> new ResourceNotFoundException("RECIPE_NOT_FOUND", "Recipe not found"));
    }

    /**
     * Public READ boundary: hides unpublished or soft-deleted recipes as {@code 404 RECIPE_NOT_FOUND}.
     */
    public Recipe requirePubliclyVisibleRecipe(UUID recipeId) {
        Recipe recipe = requireNonDeletedRecipe(recipeId);
        if (!recipe.isPublished()) {
            throw new ResourceNotFoundException("RECIPE_NOT_FOUND", "Recipe not found");
        }
        return recipe;
    }

    /**
     * Authenticated WRITE boundary: non-deleted unpublished recipes fail with {@code 422 RECIPE_NOT_PUBLIC}.
     */
    public Recipe requirePublishedRecipeForInteraction(UUID recipeId) {
        Recipe recipe = requireNonDeletedRecipe(recipeId);
        if (!recipe.isPublished()) {
            throw new UnprocessableEntityException(
                    "RECIPE_NOT_PUBLIC",
                    "Only published recipes accept public interactions"
            );
        }
        return recipe;
    }

    public String sanitizeOptionalPlainText(String rawValue, String fieldName, int maxLength) {
        String trimmed = NormalizationUtils.trimToNull(rawValue);
        if (trimmed == null) {
            return null;
        }
        NormalizationUtils.rejectHtmlMarkup(trimmed, fieldName);
        if (trimmed.length() > maxLength) {
            throw new BadRequestException(fieldName + " must not exceed " + maxLength + " characters");
        }
        return trimmed;
    }

    public String sanitizeRequiredPlainText(String rawValue, String fieldName, int maxLength) {
        String trimmed = sanitizeOptionalPlainText(rawValue, fieldName, maxLength);
        if (trimmed == null) {
            throw new BadRequestException("VALIDATION_ERROR", fieldName + " must not be blank");
        }
        return trimmed;
    }

    public Sort withDeterministicIdTieBreaker(Sort sort) {
        boolean hasIdOrder = sort.stream().anyMatch(order -> "id".equals(order.getProperty()));
        if (hasIdOrder) {
            return sort;
        }
        List<Sort.Order> orders = new ArrayList<>();
        sort.forEach(orders::add);
        orders.add(Sort.Order.asc("id"));
        return Sort.by(orders);
    }
}
