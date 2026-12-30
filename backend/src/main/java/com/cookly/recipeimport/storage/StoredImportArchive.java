package com.cookly.recipeimport.storage;

/**
 * Metadata for a verified staged import ZIP stored privately outside web-served roots.
 */
public record StoredImportArchive(
        String storageKey,
        String sha256Hex,
        long sizeBytes
) {
}
