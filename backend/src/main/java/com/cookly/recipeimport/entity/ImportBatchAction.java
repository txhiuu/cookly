package com.cookly.recipeimport.entity;

/**
 * Resolution action planned or executed for an individual recipe row in an import batch (R1-B).
 * {@code SKIP} is intentionally absent so rows are never silently skipped.
 */
public enum ImportBatchAction {
    CREATE,
    UPDATE,
    ERROR
}
