package com.cookly.category.service;

import com.cookly.category.dto.CategoryDashboardStatistics;

import com.cookly.category.dto.CategoryResponse;
import com.cookly.category.dto.CategorySummaryResponse;
import com.cookly.category.dto.CreateCategoryRequest;
import com.cookly.category.dto.UpdateCategoryRequest;
import com.cookly.category.entity.Category;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * Domain service boundary for managing curated dish categories and providing inter-module category lookup.
 */
public interface CategoryService {

    CategoryResponse create(CreateCategoryRequest request);

    CategoryResponse create(UUID adminActorId, CreateCategoryRequest request);

    CategoryResponse update(UUID categoryId, UpdateCategoryRequest request);

    CategoryResponse update(UUID adminActorId, UUID categoryId, UpdateCategoryRequest request);

    CategoryResponse updateStatus(UUID categoryId, boolean active);

    void softDelete(UUID categoryId);

    CategoryResponse getById(UUID categoryId);

    CategorySummaryResponse getActiveBySlug(String slug);

    Page<CategorySummaryResponse> listActiveCategories(Pageable pageable);

    Page<CategoryResponse> searchCategories(String keyword, Boolean active, Pageable pageable);

    /**
     * Inter-module boundary lookup for Recipe Core (WP06): requires a non-deleted, active category.
     */
    Category requireUsableCategory(UUID categoryId);

    /**
     * Locking lookup for Recipe write flows (WP06-C/D): acquires a shared row lock on the active
     * category before binding a recipe reference. Must always be acquired BEFORE locking ingredients.
     */
    Category requireUsableCategoryForReference(UUID categoryId);

    /**
     * Inter-module boundary lookup for Recipe Excel Import (Batch 04) by canonical {@code category_code}.
     */
    Category requireUsableCategoryByCode(String code);

    /**
     * Batch inter-module lookup for non-deleted categories keyed by uppercase canonical {@code code}.
     */
    Map<String, Category> findNonDeletedByCodes(Collection<String> codes);

    CategoryDashboardStatistics getAdminCategoryStatistics();
}
