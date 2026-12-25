package com.cookly.recipe.service;

import com.cookly.media.service.MediaAssetReferenceChecker;
import com.cookly.recipe.repository.RecipeImageRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Checks whether a Cloudinary {@code public_id} is referenced by any {@code recipe_images} row,
 * intentionally including soft-deleted recipes so historical recovery and restore remain intact.
 */
@Service
public class RecipeMediaAssetReferenceChecker implements MediaAssetReferenceChecker {

    private final RecipeImageRepository recipeImageRepository;

    public RecipeMediaAssetReferenceChecker(RecipeImageRepository recipeImageRepository) {
        this.recipeImageRepository = Objects.requireNonNull(
                recipeImageRepository,
                "recipeImageRepository must not be null"
        );
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isPublicIdInUse(String publicId) {
        if (publicId == null || publicId.isBlank()) {
            return false;
        }
        return recipeImageRepository.existsByCloudinaryPublicId(publicId.trim());
    }

    @Override
    @Transactional(readOnly = true)
    public Set<String> findPublicIdsInUse(Collection<String> publicIds) {
        Set<String> cleanIds = sanitizeIds(publicIds);
        if (cleanIds.isEmpty()) {
            return Set.of();
        }
        return recipeImageRepository.findReferencedPublicIds(cleanIds);
    }

    private static Set<String> sanitizeIds(Collection<String> publicIds) {
        if (publicIds == null || publicIds.isEmpty()) {
            return Set.of();
        }
        Set<String> clean = new LinkedHashSet<>();
        for (String publicId : publicIds) {
            if (publicId != null && !publicId.isBlank()) {
                clean.add(publicId.trim());
            }
        }
        return clean;
    }
}
