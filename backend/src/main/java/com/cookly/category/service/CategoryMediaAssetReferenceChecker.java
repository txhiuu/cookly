package com.cookly.category.service;

import com.cookly.category.repository.CategoryRepository;
import com.cookly.media.service.MediaAssetReferenceChecker;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Checks whether a Cloudinary {@code public_id} is referenced by {@code categories.image_public_id},
 * independent of category {@code is_active} or {@code deleted_at}.
 */
@Service
public class CategoryMediaAssetReferenceChecker implements MediaAssetReferenceChecker {

    private final CategoryRepository categoryRepository;

    public CategoryMediaAssetReferenceChecker(CategoryRepository categoryRepository) {
        this.categoryRepository = Objects.requireNonNull(
                categoryRepository,
                "categoryRepository must not be null"
        );
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isPublicIdInUse(String publicId) {
        if (publicId == null || publicId.isBlank()) {
            return false;
        }
        return categoryRepository.existsByImagePublicId(publicId.trim());
    }

    @Override
    @Transactional(readOnly = true)
    public Set<String> findPublicIdsInUse(Collection<String> publicIds) {
        Set<String> cleanIds = sanitizeIds(publicIds);
        if (cleanIds.isEmpty()) {
            return Set.of();
        }
        return categoryRepository.findReferencedImagePublicIds(cleanIds);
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
