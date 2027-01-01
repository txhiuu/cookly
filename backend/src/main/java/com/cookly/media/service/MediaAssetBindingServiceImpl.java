package com.cookly.media.service;

import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.ConflictException;
import com.cookly.common.exception.ForbiddenException;
import com.cookly.common.exception.UnauthorizedException;
import com.cookly.media.config.MediaProperties;
import com.cookly.media.entity.MediaAsset;
import com.cookly.media.entity.MediaAssetScope;
import com.cookly.media.entity.MediaAssetStatus;
import com.cookly.media.repository.MediaAssetRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Transactional asset binding coordinator joining business writes ({@code Propagation.MANDATORY})
 * with pessimistic row locking and cross-module reference verification.
 */
@Service
public class MediaAssetBindingServiceImpl implements MediaAssetBindingService {

    private final MediaProperties mediaProperties;
    private final MediaAssetRepository mediaAssetRepository;
    private final List<MediaAssetReferenceChecker> referenceCheckers;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    @Autowired
    public MediaAssetBindingServiceImpl(
            MediaProperties mediaProperties,
            MediaAssetRepository mediaAssetRepository,
            List<MediaAssetReferenceChecker> referenceCheckers,
            ApplicationEventPublisher eventPublisher,
            Clock clock
    ) {
        this.mediaProperties = Objects.requireNonNull(mediaProperties, "mediaProperties must not be null");
        this.mediaAssetRepository = Objects.requireNonNull(mediaAssetRepository, "mediaAssetRepository must not be null");
        this.referenceCheckers = referenceCheckers == null ? List.of() : List.copyOf(referenceCheckers);
        this.eventPublisher = Objects.requireNonNull(eventPublisher, "eventPublisher must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    public boolean isStrictAssetVerificationEnabled() {
        return mediaProperties.isStrictAssetVerification();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Map<String, ClaimedMediaAsset> claimRecipeImages(
            UUID actorId,
            boolean isAdmin,
            Collection<String> publicIds
    ) {
        return claimAssetsInternal(actorId, isAdmin, MediaAssetScope.RECIPE_IMAGE, publicIds);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Map<String, String> resolveExistingRecipeImageUrls(
            Collection<String> keptPublicIds,
            Map<String, String> existingSavedUrlsByPublicId
    ) {
        return resolveExistingImagesInternal(
                MediaAssetScope.RECIPE_IMAGE,
                "recipe image",
                keptPublicIds,
                existingSavedUrlsByPublicId
        );
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Map<String, ClaimedMediaAsset> claimCommunityPostImages(
            UUID actorId,
            boolean isAdmin,
            Collection<String> publicIds
    ) {
        return claimAssetsInternal(actorId, isAdmin, MediaAssetScope.COMMUNITY_POST_IMAGE, publicIds);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Map<String, String> resolveExistingCommunityPostImageUrls(
            Collection<String> keptPublicIds,
            Map<String, String> existingSavedUrlsByPublicId
    ) {
        return resolveExistingImagesInternal(
                MediaAssetScope.COMMUNITY_POST_IMAGE,
                "community post image",
                keptPublicIds,
                existingSavedUrlsByPublicId
        );
    }

    private Map<String, String> resolveExistingImagesInternal(
            MediaAssetScope expectedScope,
            String scopeLabel,
            Collection<String> keptPublicIds,
            Map<String, String> existingSavedUrlsByPublicId
    ) {
        List<String> sortedIds = sortDistinctNonBlank(keptPublicIds);
        if (sortedIds.isEmpty()) {
            return Map.of();
        }

        Map<String, MediaAsset> byPublicId = mediaAssetRepository.findAllByPublicIdIn(sortedIds)
                .stream()
                .collect(Collectors.toMap(MediaAsset::getPublicId, Function.identity()));

        Map<String, String> resolved = new LinkedHashMap<>();
        boolean strict = mediaProperties.isStrictAssetVerification();

        for (String publicId : sortedIds) {
            MediaAsset tracked = byPublicId.get(publicId);
            if (tracked == null) {
                if (strict) {
                    throw new BadRequestException(
                            "MEDIA_ASSET_NOT_FOUND",
                            "Referenced media asset does not exist: " + publicId
                    );
                }
                String savedUrl = existingSavedUrlsByPublicId != null ? existingSavedUrlsByPublicId.get(publicId) : null;
                if (savedUrl != null) {
                    resolved.put(publicId, savedUrl);
                }
                continue;
            }
            if (tracked.getAssetScope() != expectedScope) {
                throw new BadRequestException(
                        "MEDIA_SCOPE_MISMATCH",
                        "Media asset scope mismatch for " + scopeLabel
                );
            }
            if (tracked.getStatus() != MediaAssetStatus.ATTACHED) {
                throw new ConflictException(
                        "MEDIA_ASSET_NOT_ATTACHED",
                        "Existing " + scopeLabel + " asset is no longer ATTACHED (status: " + tracked.getStatus() + ")"
                );
            }
            resolved.put(publicId, requireTrustedSecureUrl(tracked));
        }
        return Map.copyOf(resolved);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public ResolvedCatalogImage resolveCatalogImageForCreate(
            UUID actorId,
            boolean isAdmin,
            MediaAssetScope expectedScope,
            String rawPublicId,
            String rawClientUrl
    ) {
        validateCatalogScope(expectedScope);
        String publicId = trimNullable(rawPublicId);
        String clientUrl = trimNullable(rawClientUrl);

        if (publicId == null) {
            if (clientUrl != null && mediaProperties.isStrictAssetVerification()) {
                throw new BadRequestException(
                        "MEDIA_PUBLIC_ID_REQUIRED",
                        "Image public ID is required when image URL is supplied under strict asset verification"
                );
            }
            return new ResolvedCatalogImage(null, clientUrl);
        }

        Map<String, ClaimedMediaAsset> claimed = claimAssetsInternal(actorId, isAdmin, expectedScope, List.of(publicId));
        ClaimedMediaAsset claimedAsset = claimed.get(publicId);
        if (claimedAsset != null) {
            return new ResolvedCatalogImage(claimedAsset.publicId(), claimedAsset.secureUrl());
        }
        return new ResolvedCatalogImage(publicId, clientUrl);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public ResolvedCatalogImage resolveCatalogImageForUpdate(
            UUID actorId,
            boolean isAdmin,
            MediaAssetScope expectedScope,
            String oldPublicId,
            String oldSavedUrl,
            String newRawPublicId,
            String newRawClientUrl
    ) {
        validateCatalogScope(expectedScope);
        String normalizedOldId = trimNullable(oldPublicId);
        String normalizedNewId = trimNullable(newRawPublicId);
        String clientUrl = trimNullable(newRawClientUrl);

        if (normalizedNewId == null) {
            if (clientUrl != null && mediaProperties.isStrictAssetVerification()) {
                throw new BadRequestException(
                        "MEDIA_PUBLIC_ID_REQUIRED",
                        "Image public ID is required when image URL is supplied under strict asset verification"
                );
            }
            return new ResolvedCatalogImage(null, clientUrl);
        }

        if (Objects.equals(normalizedOldId, normalizedNewId)) {
            MediaAsset tracked = mediaAssetRepository.findByPublicId(normalizedOldId).orElse(null);
            if (tracked == null) {
                if (mediaProperties.isStrictAssetVerification()) {
                    throw new BadRequestException(
                            "MEDIA_ASSET_NOT_FOUND",
                            "Referenced media asset does not exist: " + normalizedOldId
                    );
                }
                return new ResolvedCatalogImage(
                        normalizedOldId,
                        clientUrl != null ? clientUrl : trimNullable(oldSavedUrl)
                );
            }
            if (tracked.getAssetScope() != expectedScope) {
                throw new BadRequestException(
                        "MEDIA_SCOPE_MISMATCH",
                        "Media asset scope mismatch (expected " + expectedScope + ")"
                );
            }
            if (tracked.getStatus() != MediaAssetStatus.ATTACHED) {
                throw new ConflictException(
                        "MEDIA_ASSET_NOT_ATTACHED",
                        "Retained catalog media asset is no longer ATTACHED (status: " + tracked.getStatus() + ")"
                );
            }
            return new ResolvedCatalogImage(tracked.getPublicId(), requireTrustedSecureUrl(tracked));
        }

        return resolveCatalogImageForCreate(actorId, isAdmin, expectedScope, normalizedNewId, clientUrl);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void releaseRemovedAssets(Collection<String> removedPublicIds) {
        List<String> sortedIds = sortDistinctNonBlank(removedPublicIds);
        if (sortedIds.isEmpty()) {
            return;
        }

        Set<String> stillInUse = findAllReferencedPublicIds(sortedIds);
        List<String> unreferencedIds = sortedIds.stream()
                .filter(id -> !stillInUse.contains(id))
                .toList();
        if (unreferencedIds.isEmpty()) {
            return;
        }

        List<MediaAsset> lockedAssets =
                mediaAssetRepository.findAllByPublicIdInOrderByPublicIdAscForUpdate(unreferencedIds);
        if (lockedAssets.isEmpty()) {
            return;
        }

        Instant now = clock.instant();
        List<MediaAsset> transitioned = new ArrayList<>();
        List<UUID> releasedAssetIds = new ArrayList<>();
        for (MediaAsset asset : lockedAssets) {
            if (asset.getStatus() == MediaAssetStatus.ATTACHED) {
                asset.markDeletePendingFromAttachedRelease(now);
                transitioned.add(asset);
                releasedAssetIds.add(asset.getId());
            }
        }
        if (!transitioned.isEmpty()) {
            mediaAssetRepository.saveAllAndFlush(transitioned);
            eventPublisher.publishEvent(new MediaAssetCleanupRequestedEvent(List.copyOf(releasedAssetIds)));
        }
    }

    private Map<String, ClaimedMediaAsset> claimAssetsInternal(
            UUID actorId,
            boolean isAdmin,
            MediaAssetScope expectedScope,
            Collection<String> rawPublicIds
    ) {
        List<String> sortedIds = sortDistinctNonBlank(rawPublicIds);
        if (sortedIds.isEmpty()) {
            return Map.of();
        }

        // Deterministic ascending row locks prevent AB-BA deadlocks across concurrent multi-image writes.
        Map<String, MediaAsset> lockedByPublicId = new HashMap<>();
        for (MediaAsset locked : mediaAssetRepository.findAllByPublicIdInOrderByPublicIdAscForUpdate(sortedIds)) {
            lockedByPublicId.put(locked.getPublicId(), locked);
        }

        boolean strict = mediaProperties.isStrictAssetVerification();
        Instant now = clock.instant();
        Map<String, ClaimedMediaAsset> claimedMap = new LinkedHashMap<>();
        List<MediaAsset> updatedAssets = new ArrayList<>();

        for (String publicId : sortedIds) {
            MediaAsset asset = lockedByPublicId.get(publicId);
            if (asset == null) {
                if (strict) {
                    throw new BadRequestException(
                            "MEDIA_ASSET_NOT_FOUND",
                            "Referenced media asset does not exist: " + publicId
                    );
                }
                continue;
            }

            if (asset.getAssetScope() != expectedScope) {
                throw new BadRequestException(
                        "MEDIA_SCOPE_MISMATCH",
                        "Media asset cannot be used for " + expectedScope + " (actual scope: " + asset.getAssetScope() + ")"
                );
            }
            if (actorId == null) {
                throw new UnauthorizedException("Authenticated principal is required to claim media assets");
            }
            if (!isAdmin && !asset.getUploadedBy().equals(actorId)) {
                throw new ForbiddenException(
                        "MEDIA_ASSET_FORBIDDEN",
                        "You do not have permission to attach another user's media asset"
                );
            }
            if (asset.getStatus() != MediaAssetStatus.STAGED) {
                throw new ConflictException(
                        "MEDIA_ASSET_NOT_STAGED",
                        "Media asset must be in STAGED status before claiming (current status: " + asset.getStatus() + ")"
                );
            }
            if (asset.getStagedExpiresAt() != null && !asset.getStagedExpiresAt().isAfter(now)) {
                throw new ConflictException(
                        "MEDIA_ASSET_EXPIRED",
                        "Staged media asset has expired and can no longer be attached"
                );
            }

            String trustedUrl = requireTrustedSecureUrl(asset);
            asset.markAttached(now);
            updatedAssets.add(asset);
            claimedMap.put(publicId, new ClaimedMediaAsset(
                    asset.getId(),
                    asset.getPublicId(),
                    trustedUrl,
                    asset.getAssetScope()
            ));
        }

        if (!updatedAssets.isEmpty()) {
            mediaAssetRepository.saveAllAndFlush(updatedAssets);
        }
        return Map.copyOf(claimedMap);
    }

    private Set<String> findAllReferencedPublicIds(Collection<String> publicIds) {
        if (publicIds == null || publicIds.isEmpty() || referenceCheckers.isEmpty()) {
            return Set.of();
        }
        Set<String> referenced = new LinkedHashSet<>();
        for (MediaAssetReferenceChecker checker : referenceCheckers) {
            referenced.addAll(checker.findPublicIdsInUse(publicIds));
        }
        return referenced;
    }

    private static void validateCatalogScope(MediaAssetScope scope) {
        if (scope != MediaAssetScope.CATEGORY_IMAGE && scope != MediaAssetScope.INGREDIENT_IMAGE) {
            throw new IllegalArgumentException("Expected catalog media scope, got: " + scope);
        }
    }

    private static String requireTrustedSecureUrl(MediaAsset asset) {
        String secureUrl = trimNullable(asset.getSecureUrl());
        if (secureUrl == null || !secureUrl.toLowerCase().startsWith("https://")) {
            throw new ConflictException(
                    "MEDIA_ASSET_INVALID_URL",
                    "Tracked media asset does not hold a valid HTTPS secure_url"
            );
        }
        return secureUrl;
    }

    private static List<String> sortDistinctNonBlank(Collection<String> rawIds) {
        if (rawIds == null || rawIds.isEmpty()) {
            return List.of();
        }
        TreeSet<String> sorted = new TreeSet<>();
        for (String id : rawIds) {
            String trimmed = trimNullable(id);
            if (trimmed != null) {
                sorted.add(trimmed);
            }
        }
        return List.copyOf(sorted);
    }

    private static String trimNullable(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
