package com.cookly.recipeimport.model;

import com.cookly.recipeimport.entity.ImportBatchAction;
import com.cookly.recipeimport.entity.ImportBatchStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.UUID;

/**
 * Canonical execution summary persisted to {@code import_batches.result_json} and returned
 * cleanly on initial Confirm as well as idempotent Confirm replays.
 * Uses ISO-8601 UTC strings for timestamps for strict Hibernate 7 {@code SqlTypes.JSON} portability.
 */
@Schema(description = "Canonical result payload for a completed bulk recipe import batch")
public record ImportBatchResultPayload(
        UUID batchId,
        ImportBatchStatus status,
        int createdCount,
        int updatedCount,
        int errorItemCount,
        @Schema(description = "ISO-8601 UTC confirmation start timestamp")
        String confirmedAt,
        @Schema(description = "ISO-8601 UTC completion timestamp")
        String completedAt,
        List<ImportedRecipeOutcome> items
) {
    public ImportBatchResultPayload {
        items = items == null ? List.of() : List.copyOf(items);
    }

    @Schema(description = "Outcome of an individual imported recipe item")
    public record ImportedRecipeOutcome(
            int rowNumber,
            String recipeCode,
            ImportBatchAction action,
            UUID recipeId,
            String slug,
            String recipeStatus,
            long version,
            int uploadedImageCount
    ) {
    }
}
