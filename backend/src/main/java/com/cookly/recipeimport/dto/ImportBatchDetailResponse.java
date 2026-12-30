package com.cookly.recipeimport.dto;

import com.cookly.recipeimport.entity.ImportBatchStatus;
import com.cookly.recipeimport.model.ImportBatchResultPayload;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Detailed preview/history response containing batch status, counts, global issues,
 * per-recipe items, and confirm execution outcomes once completed.
 */
@Schema(description = "Detailed state and validation breakdown of a bulk recipe import batch")
public record ImportBatchDetailResponse(
        UUID batchId,
        ImportBatchStatus status,
        String originalFilename,
        String archiveSha256,
        long archiveSizeBytes,
        int totalRecipes,
        int createCount,
        int updateCount,
        int errorItemCount,
        int validCount,
        int warningCount,
        int errorCount,
        boolean canConfirm,
        UUID uploadedById,
        String uploadedByEmail,
        UUID confirmedById,
        String confirmedByEmail,
        Instant expiresAt,
        Instant confirmedAt,
        Instant completedAt,
        Instant cancelledAt,
        String failureReason,
        long version,
        Instant createdAt,
        Instant updatedAt,
        List<ImportIssue> globalErrors,
        List<ImportBatchItemResponse> items,
        ImportBatchResultPayload result
) {
    public ImportBatchDetailResponse {
        globalErrors = globalErrors == null ? List.of() : List.copyOf(globalErrors);
        items = items == null ? List.of() : List.copyOf(items);
    }
}
