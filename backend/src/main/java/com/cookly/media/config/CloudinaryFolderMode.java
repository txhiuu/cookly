package com.cookly.media.config;

/**
 * Cloudinary Media Library folder mode configured explicitly for the target product environment.
 * See Cloudinary documentation for FIXED vs DYNAMIC folder mode upload API behavior.
 */
public enum CloudinaryFolderMode {
    FIXED,
    DYNAMIC
}
