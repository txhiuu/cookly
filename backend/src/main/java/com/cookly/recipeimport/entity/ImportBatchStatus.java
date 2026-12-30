package com.cookly.recipeimport.entity;

/**
 * Lifecycle state machine for bulk ZIP/Excel recipe import batches (R1-A).
 */
public enum ImportBatchStatus {
    PREVIEWED,
    PREVIEW_FAILED,
    CONFIRMING,
    COMPLETED,
    FAILED,
    CANCELLED,
    EXPIRED
}
