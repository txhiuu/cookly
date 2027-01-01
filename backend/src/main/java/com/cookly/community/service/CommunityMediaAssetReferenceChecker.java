package com.cookly.community.service;

import com.cookly.community.repository.CommunityPostImageRepository;
import com.cookly.media.service.MediaAssetReferenceChecker;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Checks whether a Cloudinary {@code public_id} is referenced by any {@code community_post_images} row,
 * intentionally preserving images of soft-deleted posts until removed cleanly or superseded by an edit.
 */
@Service
public class CommunityMediaAssetReferenceChecker implements MediaAssetReferenceChecker {

    private final CommunityPostImageRepository communityPostImageRepository;

    public CommunityMediaAssetReferenceChecker(CommunityPostImageRepository communityPostImageRepository) {
        this.communityPostImageRepository = Objects.requireNonNull(
                communityPostImageRepository,
                "communityPostImageRepository must not be null"
        );
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isPublicIdInUse(String publicId) {
        if (publicId == null || publicId.isBlank()) {
            return false;
        }
        return communityPostImageRepository.existsByCloudinaryPublicId(publicId.trim());
    }

    @Override
    @Transactional(readOnly = true)
    public Set<String> findPublicIdsInUse(Collection<String> publicIds) {
        Set<String> cleanIds = sanitizeIds(publicIds);
        if (cleanIds.isEmpty()) {
            return Set.of();
        }
        return communityPostImageRepository.findReferencedPublicIds(cleanIds);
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
