package com.cookly.recipeimport.entity;

/**
 * Execution/validation state for an individual recipe row in an import batch (R1-B).
 */
public enum ImportBatchItemStatus {
    VALID,
    INVALID,
    APPLIED,
    FAILED
}
