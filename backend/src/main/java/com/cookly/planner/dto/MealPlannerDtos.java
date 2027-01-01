package com.cookly.planner.dto;

import com.cookly.recipe.dto.RecipeSummaryResponse;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class MealPlannerDtos {

    private MealPlannerDtos() {
    }

    public record MealPlanSummaryResponse(
            UUID id,
            String title,
            boolean defaultPlan,
            LocalDate startDate,
            LocalDate endDate,
            long version,
            Instant createdAt,
            Instant updatedAt
    ) {
    }

    public record MealPlanEntryResponse(
            UUID id,
            UUID mealPlanId,
            LocalDate planDate,
            String mealSlot,
            UUID recipeId,
            String recipeTitleSnapshot,
            int servings,
            String notes,
            boolean recipeAvailable,
            String unavailableReason,
            RecipeSummaryResponse recipeSummary,
            long version,
            Instant createdAt,
            Instant updatedAt
    ) {
    }

    public record MealPlanCurrentResponse(
            MealPlanSummaryResponse plan,
            LocalDate fromDate,
            LocalDate toDate,
            List<MealPlanEntryResponse> entries
    ) {
    }

    public record MealPlanEntriesResponse(
            UUID mealPlanId,
            LocalDate fromDate,
            LocalDate toDate,
            List<MealPlanEntryResponse> entries
    ) {
    }

    public record CreateMealPlanRequest(
            String title,
            LocalDate startDate,
            LocalDate endDate
    ) {
    }

    public record UpsertMealSlotRequest(
            LocalDate planDate,
            String mealSlot,
            UUID recipeId,
            Integer servings,
            String notes,
            Boolean replaceIfOccupied
    ) {
    }

    public record UpdateMealPlanEntryRequest(
            LocalDate planDate,
            String mealSlot,
            UUID recipeId,
            Integer servings,
            String notes,
            Boolean clearNotes
    ) {
    }

    public record MealSlotMutationResult(
            MealPlanEntryResponse entry,
            boolean created
    ) {
    }
}
