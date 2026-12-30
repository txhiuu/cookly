package com.cookly.recipeimport.repository;

import com.cookly.recipeimport.entity.ImportBatchItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

/**
 * Persistence repository for per-recipe {@link ImportBatchItem} rows inside an import session.
 */
public interface ImportBatchItemRepository extends JpaRepository<ImportBatchItem, UUID> {

    List<ImportBatchItem> findAllByBatchIdOrderByRowNumberAsc(UUID batchId);

    List<ImportBatchItem> findAllByBatchIdOrderByRecipeCodeAsc(UUID batchId);
}
