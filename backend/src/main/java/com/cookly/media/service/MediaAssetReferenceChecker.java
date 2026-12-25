package com.cookly.media.service;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Cross-module SPI implemented by domain modules that store references to Cloudinary {@code public_id} values.
 * Directions remain strictly unidirectional ({@code recipe / category / ingredient -> media -> common})
 * so {@code media} never deletes an asset still referenced anywhere in the database.
 */
public interface MediaAssetReferenceChecker {

    /**
     * Returns {@code true} if the specified {@code publicId} is currently referenced
     * by any entity owned by the implementing module (including soft-deleted records).
     */
    boolean isPublicIdInUse(String publicId);

    /**
     * Batch variant returning the subset of {@code publicIds} currently referenced by this module.
     */
    default Set<String> findPublicIdsInUse(Collection<String> publicIds) {
        if (publicIds == null || publicIds.isEmpty()) {
            return Set.of();
        }
        Set<String> inUse = new LinkedHashSet<>();
        for (String publicId : publicIds) {
            if (publicId != null && !publicId.isBlank() && isPublicIdInUse(publicId)) {
                inUse.add(publicId.trim());
            }
        }
        return inUse;
    }
}
