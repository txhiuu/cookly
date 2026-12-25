package com.cookly.media.service;

import com.cookly.common.exception.ConflictException;
import com.cookly.common.exception.ForbiddenException;
import com.cookly.common.exception.ResourceNotFoundException;
import com.cookly.media.entity.MediaAsset;
import com.cookly.media.entity.MediaAssetScope;
import com.cookly.media.entity.MediaAssetStatus;
import com.cookly.media.provider.MediaUploadResult;
import com.cookly.media.repository.MediaAssetRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Isolates short PostgreSQL {@code REQUIRES_NEW} transactions for {@link MediaAsset} lifecycle transitions
 * so external Cloudinary HTTP calls never hold open database transactions or row locks.
 */
@Service
public class MediaAssetStateService {

    private final MediaAssetRepository mediaAssetRepository;
    private final Clock clock;

    public MediaAssetStateService(MediaAssetRepository mediaAssetRepository, Clock clock) {
        this.mediaAssetRepository = Objects.requireNonNull(mediaAssetRepository, "mediaAssetRepository must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public MediaAsset reserveUploadPending(
            UUID actorId,
            MediaAssetScope scope,
            String publicId,
            Instant uploadLeaseExpiresAt
    ) {
        MediaAsset pending = MediaAsset.createUploadPending(publicId, scope, actorId, uploadLeaseExpiresAt);
        return mediaAssetRepository.saveAndFlush(pending);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public MediaAsset markStaged(UUID assetId, MediaUploadResult result, Instant stagedExpiresAt) {
        MediaAsset asset = mediaAssetRepository.findByIdForUpdate(assetId)
                .orElseThrow(() -> new ResourceNotFoundException("MEDIA_ASSET_NOT_FOUND", "Media asset not found"));
        asset.markStaged(
                result.secureUrl(),
                result.format(),
                result.width(),
                result.height(),
                result.bytes(),
                stagedExpiresAt
        );
        return mediaAssetRepository.saveAndFlush(asset);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markUploadRejectedDefinitively(UUID assetId, String sanitizedError) {
        mediaAssetRepository.findByIdForUpdate(assetId).ifPresent(asset -> {
            if (asset.getStatus() == MediaAssetStatus.UPLOAD_PENDING) {
                asset.markUploadRejected(clock.instant(), sanitizedError);
                mediaAssetRepository.saveAndFlush(asset);
            }
        });
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordUploadPendingNote(UUID assetId, String sanitizedError) {
        mediaAssetRepository.findByIdForUpdate(assetId).ifPresent(asset -> {
            if (asset.getStatus() == MediaAssetStatus.UPLOAD_PENDING) {
                asset.recordPendingUploadFailureNote(sanitizedError);
                mediaAssetRepository.saveAndFlush(asset);
            }
        });
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public boolean isPublicIdClaimedByAnotherAsset(String publicId, UUID excludeAssetId) {
        if (publicId == null || publicId.isBlank() || excludeAssetId == null) {
            return false;
        }
        return mediaAssetRepository.existsByPublicIdAndIdNotAndStatusNot(
                publicId,
                excludeAssetId,
                MediaAssetStatus.DELETED
        );
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordUploadMismatchRecovery(UUID assetId, String structuredPayload) {
        mediaAssetRepository.findByIdForUpdate(assetId).ifPresent(asset -> {
            if (asset.getStatus() == MediaAssetStatus.UPLOAD_PENDING) {
                asset.recordMismatchRecoveryPending(structuredPayload);
                mediaAssetRepository.saveAndFlush(asset);
            }
        });
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markUploadMismatchCompensatedDeleted(UUID assetId, Instant deletedAt, String structuredAuditPayload) {
        mediaAssetRepository.findByIdForUpdate(assetId).ifPresent(asset -> {
            if (asset.getStatus() == MediaAssetStatus.UPLOAD_PENDING) {
                asset.markUploadMismatchCompensatedDeleted(deletedAt, structuredAuditPayload);
                mediaAssetRepository.saveAndFlush(asset);
            }
        });
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public StagedDiscardPreparation prepareStagedDiscard(
            UUID assetId,
            UUID actorId,
            boolean isAdmin,
            Instant nextDeleteAttemptAt
    ) {
        MediaAsset asset = mediaAssetRepository.findByIdForUpdate(assetId)
                .orElseThrow(() -> new ResourceNotFoundException("MEDIA_ASSET_NOT_FOUND", "Media asset not found"));

        if (!isAdmin && !asset.getUploadedBy().equals(actorId)) {
            throw new ForbiddenException(
                    "MEDIA_ASSET_FORBIDDEN",
                    "You do not have permission to discard this media asset"
            );
        }

        if (asset.getStatus() == MediaAssetStatus.DELETED) {
            return new StagedDiscardPreparation(asset.getId(), asset.getPublicId(), true);
        }
        if (asset.getStatus() == MediaAssetStatus.ATTACHED) {
            throw new ConflictException(
                    "MEDIA_ASSET_ALREADY_ATTACHED",
                    "Attached media asset cannot be discarded"
            );
        }
        if (asset.getStatus() != MediaAssetStatus.STAGED) {
            throw new ConflictException(
                    "MEDIA_ASSET_NOT_STAGED",
                    "Only staged media assets can be discarded (current status: " + asset.getStatus() + ")"
            );
        }

        asset.markDeletePending(nextDeleteAttemptAt, "Staged asset discarded by caller");
        mediaAssetRepository.saveAndFlush(asset);
        return new StagedDiscardPreparation(asset.getId(), asset.getPublicId(), false);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markDeletedAfterDestroy(UUID assetId) {
        MediaAsset asset = mediaAssetRepository.findByIdForUpdate(assetId)
                .orElseThrow(() -> new ResourceNotFoundException("MEDIA_ASSET_NOT_FOUND", "Media asset not found"));
        if (asset.getStatus() != MediaAssetStatus.DELETED) {
            asset.markDeleted(clock.instant());
            mediaAssetRepository.saveAndFlush(asset);
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordDeleteRetryFailure(
            UUID assetId,
            Instant nextDeleteAttemptAt,
            String sanitizedError,
            int maxAttempts
    ) {
        mediaAssetRepository.findByIdForUpdate(assetId).ifPresent(asset -> {
            if (asset.getStatus() == MediaAssetStatus.DELETE_PENDING) {
                asset.recordDeleteRetryFailure(nextDeleteAttemptAt, sanitizedError, maxAttempts);
                mediaAssetRepository.saveAndFlush(asset);
            }
        });
    }

    public record StagedDiscardPreparation(UUID assetId, String publicId, boolean alreadyDeleted) {
    }
}
