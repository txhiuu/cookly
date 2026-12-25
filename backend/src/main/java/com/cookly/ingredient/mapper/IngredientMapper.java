package com.cookly.ingredient.mapper;

import com.cookly.common.util.NormalizationUtils;
import com.cookly.ingredient.dto.IngredientResponse;
import com.cookly.ingredient.dto.IngredientSummaryResponse;
import com.cookly.ingredient.entity.Ingredient;
import org.springframework.stereotype.Component;

/**
 * Maps {@link Ingredient} JPA entities to safe immutable DTOs without exposing {@code deletedAt}.
 */
@Component
public class IngredientMapper {

    public IngredientResponse toResponse(Ingredient ingredient) {
        return new IngredientResponse(
                ingredient.getId(),
                ingredient.getCode(),
                ingredient.getName(),
                ingredient.getNormalizedName(),
                ingredient.getIngredientGroup(),
                ingredient.getDefaultUnit(),
                ingredient.getAllowedUnits(),
                ingredient.getImageUrl(),
                ingredient.getImagePublicId(),
                ingredient.isActive(),
                ingredient.getCreatedAt(),
                ingredient.getUpdatedAt()
        );
    }

    public IngredientSummaryResponse toSummaryResponse(Ingredient ingredient) {
        return new IngredientSummaryResponse(
                ingredient.getId(),
                ingredient.getCode(),
                ingredient.getName(),
                ingredient.getIngredientGroup(),
                ingredient.getDefaultUnit(),
                ingredient.getAllowedUnits(),
                NormalizationUtils.safeHttpUrlOrNull(ingredient.getImageUrl())
        );
    }
}
