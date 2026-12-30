package com.cookly.recipeimport.zip;

import java.util.Map;

/**
 * Validated, bounded contents extracted in-memory from an import ZIP archive.
 * Maps image paths canonically (lowercase normalized {@code images/...} -> bytes & exact relative name).
 */
public record ExtractedImportArchive(
        byte[] archiveBytes,
        byte[] workbookBytes,
        Map<String, ExtractedZipImage> imagesByNormalizedPath
) {
    public record ExtractedZipImage(
            String entryPath,
            String fileName,
            byte[] bytes
    ) {
    }
}
