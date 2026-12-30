package com.cookly.recipeimport.service;

import com.cookly.recipeimport.dto.ImportBatchDetailResponse;
import com.cookly.recipeimport.dto.ImportBatchSummaryResponse;
import com.cookly.recipeimport.entity.ImportBatchStatus;
import com.cookly.recipeimport.model.ImportBatchResultPayload;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.web.multipart.MultipartFile;

import java.util.Set;
import java.util.UUID;

/**
 * Orchestrates the 2-phase Admin bulk ZIP/Excel recipe import workflow (Preview & Validation ->
 * Transactional/Idempotent Confirm with Safe Media Staging), history queries, cancellation, and cleanup.
 */
public interface RecipeImportService {

    Sort DEFAULT_HISTORY_SORT = Sort.by(
            Sort.Order.desc("createdAt"),
            Sort.Order.asc("id")
    );

    Set<String> ALLOWED_HISTORY_SORT_FIELDS = Set.of(
            "id",
            "createdAt",
            "updatedAt",
            "expiresAt",
            "confirmedAt",
            "completedAt",
            "status",
            "totalRecipes",
            "errorCount",
            "originalFilename"
    );

    ImportBatchDetailResponse previewImport(UUID adminUserId, MultipartFile zipFile);

    ImportBatchResultPayload confirmImport(UUID batchId, UUID adminUserId);

    ImportBatchDetailResponse cancelBatch(UUID batchId, UUID adminUserId);

    Page<ImportBatchSummaryResponse> listBatches(ImportBatchStatus status, Pageable pageable);

    ImportBatchDetailResponse getBatchDetail(UUID batchId);

    int runCleanupCycle();
}
