package com.cookly.planner.dto;

import com.cookly.planner.entity.ShoppingListItemSourceRecipe;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class ShoppingListDtos {

    private ShoppingListDtos() {
    }

    public record ShoppingListSummaryResponse(
            UUID id,
            UUID mealPlanId,
            String name,
            LocalDate planFromDate,
            LocalDate planToDate,
            long totalItemsCount,
            long checkedItemsCount,
            long staleItemsCount,
            long version,
            Instant createdAt,
            Instant updatedAt
    ) {
    }

    public record ShoppingListItemResponse(
            UUID id,
            UUID ingredientId,
            String ingredientName,
            String normalizedIngredientKey,
            String ingredientGroup,
            BigDecimal quantity,
            String unit,
            String canonicalUnitKey,
            String itemSource,
            String sourceStatus,
            @JsonProperty("isChecked")
            boolean isChecked,
            List<ShoppingListItemSourceRecipe> sourceRecipes,
            int sortOrder,
            long version,
            Instant createdAt,
            Instant updatedAt
    ) {
    }

    public record ShoppingListGroupResponse(
            String ingredientGroup,
            List<ShoppingListItemResponse> items
    ) {
    }

    public record SkippedMealEntryResponse(
            UUID mealPlanEntryId,
            LocalDate planDate,
            String mealSlot,
            UUID recipeId,
            String recipeTitleSnapshot,
            String reason
    ) {
    }

    public record ShoppingListDetailResponse(
            UUID id,
            UUID mealPlanId,
            String name,
            LocalDate planFromDate,
            LocalDate planToDate,
            long totalItemsCount,
            long checkedItemsCount,
            long staleItemsCount,
            List<ShoppingListGroupResponse> groups,
            List<ShoppingListItemResponse> items,
            List<SkippedMealEntryResponse> skippedEntries,
            long version,
            Instant createdAt,
            Instant updatedAt
    ) {
    }

    public record CreateShoppingListRequest(
            String name
    ) {
    }

    public record GenerateShoppingListFromMealPlanRequest(
            UUID mealPlanId,
            LocalDate fromDate,
            LocalDate toDate,
            String name,
            String idempotencyKey
    ) {
    }

    public record RegenerateShoppingListRequest(
            LocalDate fromDate,
            LocalDate toDate
    ) {
    }

    public record CreateManualShoppingListItemRequest(
            UUID ingredientId,
            String ingredientName,
            String ingredientGroup,
            BigDecimal quantity,
            String unit
    ) {
    }

    public record UpdateShoppingListItemRequest(
            @JsonAlias({"checked", "isChecked"})
            Boolean isChecked,
            String ingredientName,
            String ingredientGroup,
            BigDecimal quantity,
            String unit,
            Boolean clearQuantity,
            Boolean clearUnit
    ) {
    }

    public record GenerateShoppingListResult(
            ShoppingListDetailResponse shoppingList,
            boolean replayed
    ) {
    }
}
