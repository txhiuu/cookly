package com.cookly.planner.service;

import com.cookly.planner.dto.MealPlannerDtos;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public interface MealPlannerService {

    List<MealPlannerDtos.MealPlanSummaryResponse> listMealPlans(UUID userId);

    MealPlannerDtos.MealPlanCurrentResponse getCurrentMealPlan(UUID userId, LocalDate fromDate, LocalDate toDate);

    MealPlannerDtos.MealPlanSummaryResponse createMealPlan(UUID userId, MealPlannerDtos.CreateMealPlanRequest request);

    MealPlannerDtos.MealPlanEntriesResponse getEntriesInRange(UUID userId, UUID planId, LocalDate fromDate, LocalDate toDate);

    MealPlannerDtos.MealSlotMutationResult upsertSlot(UUID userId, UUID planId, MealPlannerDtos.UpsertMealSlotRequest request);

    MealPlannerDtos.MealPlanEntryResponse updateEntry(UUID userId, UUID planId, UUID entryId, MealPlannerDtos.UpdateMealPlanEntryRequest request);

    void deleteEntry(UUID userId, UUID planId, UUID entryId);
}
