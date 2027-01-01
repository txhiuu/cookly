package com.cookly.media.service;

import com.cookly.media.entity.MediaAssetScope;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * Mandatory-transaction application boundary binding {@code STAGED} assets into domain entities
 * and transitioning unreferenced {@code ATTACHED} assets to {@code DELETE_PENDING} atomically
 * with PostgreSQL domain writes.
 */
public interface MediaAssetBindingService {

    boolean isStrictAssetVerificationEnabled();

    /**
     * Claims newly attached recipe images ({@code STAGED -> ATTACHED}) inside the caller's DB transaction.
     * Locks assets in deterministic ascending {@code publicId} order to prevent lock-order deadlocks.
     */
    Map<String, ClaimedMediaAsset> claimRecipeImages(UUID actorId, boolean isAdmin, Collection<String> publicIds);

    /**
     * Resolves server-trusted URLs for recipe images already referenced before an update without re-claiming them.
     */
    Map<String, String> resolveExistingRecipeImageUrls(
            Collection<String> keptPublicIds,
            Map<String, String> existingSavedUrlsByPublicId
    );

    /**
     * Validates and atomically claims all newly added {@code STAGED} assets for a community showcase post.
     */
    Map<String, ClaimedMediaAsset> claimCommunityPostImages(UUID actorId, boolean isAdmin, Collection<String> publicIds);

    /**
     * Resolves server-trusted URLs for community post images already attached before an edit without re-claiming them.
     */
    Map<String, String> resolveExistingCommunityPostImageUrls(
            Collection<String> keptPublicIds,
            Map<String, String> existingSavedUrlsByPublicId
    );

    /**
     * Validates and claims a catalog ({@code CATEGORY_IMAGE} or {@code INGREDIENT_IMAGE}) image on creation.
     */
    ResolvedCatalogImage resolveCatalogImageForCreate(
            UUID actorId,
            boolean isAdmin,
            MediaAssetScope expectedScope,
            String rawPublicId,
            String rawClientUrl
    );

    /**
     * Validates, preserves, or newly claims a catalog image on update without re-claiming kept references.
     */
    ResolvedCatalogImage resolveCatalogImageForUpdate(
            UUID actorId,
            boolean isAdmin,
            MediaAssetScope expectedScope,
            String oldPublicId,
            String oldSavedUrl,
            String newRawPublicId,
            String newRawClientUrl
    );

    /**
     * Checks cross-module references via {@link MediaAssetReferenceChecker} SPI after domain changes have
     * been flushed in the caller's active transaction, moving unreferenced {@code ATTACHED} assets to
     * {@code DELETE_PENDING} and scheduling an {@code AFTER_COMMIT} best-effort wakeup event.
     */
    void releaseRemovedAssets(Collection<String> removedPublicIds);
}
