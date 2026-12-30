package com.cookly.ingredient.service;

import com.cookly.ingredient.dto.IngredientDashboardStatistics;

import com.cookly.ingredient.dto.CreateIngredientRequest;
import com.cookly.ingredient.dto.IngredientResponse;
import com.cookly.ingredient.dto.IngredientSummaryResponse;
import com.cookly.ingredient.dto.UpdateIngredientRequest;
import com.cookly.ingredient.entity.Ingredient;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * Domain service boundary for managing standardized master ingredients and providing lookup for recipes/import.
 */
public interface IngredientService {

    IngredientResponse create(CreateIngredientRequest request);

    IngredientResponse create(UUID adminActorId, CreateIngredientRequest request);

    IngredientResponse update(UUID ingredientId, UpdateIngredientRequest request);

    IngredientResponse update(UUID adminActorId, UUID ingredientId, UpdateIngredientRequest request);

    IngredientResponse updateStatus(UUID ingredientId, boolean active);

    void softDelete(UUID ingredientId);

    IngredientResponse getById(UUID ingredientId);

    Page<IngredientSummaryResponse> searchActiveIngredients(String keyword, String ingredientGroup, Pageable pageable);

    Page<IngredientResponse> searchIngredients(String keyword, String ingredientGroup, Boolean active, Pageable pageable);

    /**
     * Inter-module boundary lookup for Recipe Core (WP06): requires a non-deleted, active ingredient.
     */
    Ingredient requireUsableIngredient(UUID ingredientId);

    /**
     * Locking lookup for Recipe write flows (WP06-C/D): acquires a shared row lock on the active
     * ingredient after category locking has already occurred.
     */
    Ingredient requireUsableIngredientForReference(UUID ingredientId);

    /**
     * Inter-module boundary lookup for Recipe Excel Import (Batch 04) by canonical {@code ingredient_code}.
     */
    Ingredient requireUsableIngredientByCode(String code);

    /**
     * Batch inter-module lookup by codes (case-insensitive) to avoid N+1 queries during Recipe/Import processing.
     */
    Map<String, Ingredient> findUsableByCodes(Collection<String> codes);

    /**
     * Batch lookup returning all non-deleted ingredients (active or inactive) keyed by uppercase canonical code.
     */
    Map<String, Ingredient> findNonDeletedByCodes(Collection<String> codes);

    /**
     * Batch inter-module lookup by IDs to avoid N+1 queries during Recipe creation or Smart Ingredient Search.
     */
    Map<UUID, Ingredient> findUsableByIds(Collection<UUID> ids);

    /**
     * Locking batch lookup for Recipe write flows (WP06-C/D): sorts distinct UUIDs in ascending
     * deterministic order and acquires shared row locks on all active non-deleted ingredients,
     * executing only after any {@code Category} reference lock.
     */
    Map<UUID, Ingredient> findUsableByIdsForReference(Collection<UUID> ids);

    IngredientDashboardStatistics getAdminIngredientStatistics();
}
