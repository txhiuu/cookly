package com.cookly.recipeimport.dto;

import com.cookly.recipeimport.entity.ImportBatchStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

/**
 * Paginated summary representation for bulk recipe import batches without internal paths or raw JSONB blobs.
 */
@Schema(description = "Summary metadata of a bulk ZIP/Excel recipe import batch")
public record ImportBatchSummaryResponse(
        UUID batchId,
        ImportBatchStatus status,
        String originalFilename,
        String archiveSha256,
        long archiveSizeBytes,
        int totalRecipes,
        int validCount,
        int warningCount,
        int errorCount,
        int globalErrorCount,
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
        Instant updatedAt
) {
}
