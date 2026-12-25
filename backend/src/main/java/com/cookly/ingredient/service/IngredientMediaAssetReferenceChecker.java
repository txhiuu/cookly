package com.cookly.ingredient.service;

import com.cookly.ingredient.repository.IngredientRepository;
import com.cookly.media.service.MediaAssetReferenceChecker;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Checks whether a Cloudinary {@code public_id} is referenced by {@code ingredients.image_public_id},
 * independent of ingredient {@code is_active} or {@code deleted_at}.
 */
@Service
public class IngredientMediaAssetReferenceChecker implements MediaAssetReferenceChecker {

    private final IngredientRepository ingredientRepository;

    public IngredientMediaAssetReferenceChecker(IngredientRepository ingredientRepository) {
        this.ingredientRepository = Objects.requireNonNull(
                ingredientRepository,
                "ingredientRepository must not be null"
        );
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isPublicIdInUse(String publicId) {
        if (publicId == null || publicId.isBlank()) {
            return false;
        }
        return ingredientRepository.existsByImagePublicId(publicId.trim());
    }

    @Override
    @Transactional(readOnly = true)
    public Set<String> findPublicIdsInUse(Collection<String> publicIds) {
        Set<String> cleanIds = sanitizeIds(publicIds);
        if (cleanIds.isEmpty()) {
            return Set.of();
        }
        return ingredientRepository.findReferencedImagePublicIds(cleanIds);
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
