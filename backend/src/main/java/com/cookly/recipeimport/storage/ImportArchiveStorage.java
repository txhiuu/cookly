package com.cookly.recipeimport.storage;

/**
 * Private staging storage abstraction for verified bulk import ZIP packages.
 * Implementations never trust client filenames and always verify SHA-256 and byte length on reload.
 */
public interface ImportArchiveStorage {

    StoredImportArchive store(byte[] zipBytes);

    byte[] loadVerified(String storageKey, String expectedSha256Hex, long expectedSizeBytes);

    void deleteIfExists(String storageKey);
}
