package com.cookly.media.service;

import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.ForbiddenException;
import com.cookly.common.exception.UnauthorizedException;
import com.cookly.media.config.MediaProperties;
import com.cookly.media.dto.MediaUploadResponse;
import com.cookly.media.entity.MediaAsset;
import com.cookly.media.entity.MediaAssetScope;
import com.cookly.media.provider.MediaDeleteResult;
import com.cookly.media.provider.MediaPublicIdMismatchException;
import com.cookly.media.provider.MediaStorageErrorKind;
import com.cookly.media.provider.MediaStorageException;
import com.cookly.media.provider.MediaStorageProvider;
import com.cookly.media.provider.MediaUploadResult;
import com.cookly.media.validation.ImageValidationService;
import com.cookly.media.validation.ValidatedImage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Coordinates image validation, authorization, transaction-free external Cloudinary operations,
 * and durable recovery-safe state transitions via {@link MediaAssetStateService}.
 */
@Service
public class MediaServiceImpl implements MediaService {

    private static final Logger log = LoggerFactory.getLogger(MediaServiceImpl.class);

    private static final int DELETE_RETRY_DELAY_SECONDS = 60;
    private static final int MAX_DELETE_ATTEMPTS_ON_DISCARD = 5;
    private static final int MAX_PUBLIC_ID_LENGTH = 255;
    private static final Pattern SAFE_COMPENSABLE_PUBLIC_ID =
            Pattern.compile("^[A-Za-z0-9][A-Za-z0-9/_-]{0,254}$");

    private final MediaProperties mediaProperties;
    private final ImageValidationService imageValidationService;
    private final MediaAssetStateService mediaAssetStateService;
    private final MediaStorageProvider mediaStorageProvider;
    private final MediaActorAuthorizationPort mediaActorAuthorizationPort;
    private final Clock clock;

    public MediaServiceImpl(
            MediaProperties mediaProperties,
            ImageValidationService imageValidationService,
            MediaAssetStateService mediaAssetStateService,
            MediaStorageProvider mediaStorageProvider,
            MediaActorAuthorizationPort mediaActorAuthorizationPort,
            Clock clock
    ) {
        this.mediaProperties = Objects.requireNonNull(mediaProperties, "mediaProperties must not be null");
        this.imageValidationService = Objects.requireNonNull(imageValidationService, "imageValidationService must not be null");
        this.mediaAssetStateService = Objects.requireNonNull(mediaAssetStateService, "mediaAssetStateService must not be null");
        this.mediaStorageProvider = Objects.requireNonNull(mediaStorageProvider, "mediaStorageProvider must not be null");
        this.mediaActorAuthorizationPort = Objects.requireNonNull(
                mediaActorAuthorizationPort,
                "mediaActorAuthorizationPort must not be null"
        );
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public MediaUploadResponse uploadStaged(
            UUID actorId,
            boolean isAdmin,
            MediaAssetScope scope,
            MultipartFile file
    ) {
        requireActorAndScopePermission(actorId, isAdmin, scope);
        ValidatedImage validated = imageValidationService.validateMultipart(file);
        return executeDurableUpload(actorId, scope, validated);
    }

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public MediaUploadResponse uploadStagedBytes(
            UUID actorId,
            MediaAssetScope scope,
            byte[] bytes,
            String originalFilename
    ) {
        if (actorId == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        MediaActorAuthorizationPort.MediaActorAuthority actor = mediaActorAuthorizationPort.findActorAuthority(actorId)
                .orElseThrow(() -> new UnauthorizedException("Authenticated user not found or deleted"));
        if (!actor.active()) {
            throw new ForbiddenException("ACCOUNT_NOT_ACTIVE", "User account is not active");
        }

        requireActorAndScopePermission(actorId, actor.admin(), scope);
        ValidatedImage validated = imageValidationService.validateBytes(bytes, originalFilename);
        return executeDurableUpload(actorId, scope, validated);
    }

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void discardStagedAsset(UUID actorId, boolean isAdmin, UUID assetId) {
        if (actorId == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        if (assetId == null) {
            throw new BadRequestException("MEDIA_INVALID_ASSET_ID", "Media asset ID must not be null");
        }

        Instant nextRetryAt = clock.instant().plusSeconds(DELETE_RETRY_DELAY_SECONDS);
        MediaAssetStateService.StagedDiscardPreparation preparation =
                mediaAssetStateService.prepareStagedDiscard(assetId, actorId, isAdmin, nextRetryAt);

        if (preparation.alreadyDeleted()) {
            return;
        }

        assertNoActiveTransaction("destroyImage");

        final MediaDeleteResult deleteResult;
        try {
            deleteResult = mediaStorageProvider.destroyImage(preparation.publicId());
        } catch (MediaStorageException ex) {
            recordDiscardFailureSafely(assetId, nextRetryAt, summarizeFailure(ex));
            throw ex;
        } catch (RuntimeException ex) {
            recordDiscardFailureSafely(assetId, nextRetryAt, summarizeFailure(ex));
            throw new MediaStorageException(
                    MediaStorageErrorKind.UNEXPECTED_RESPONSE,
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "MEDIA_STORAGE_UNAVAILABLE",
                    "Media storage provider failed while deleting staged image",
                    ex
            );
        }

        if (!deleteResult.isCompleted()) {
            MediaStorageException unexpected = new MediaStorageException(
                    MediaStorageErrorKind.UNEXPECTED_RESPONSE,
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "MEDIA_STORAGE_INVALID_RESPONSE",
                    "Media storage provider did not confirm asset deletion"
            );
            recordDiscardFailureSafely(assetId, nextRetryAt, "Unconfirmed destroy result");
            throw unexpected;
        }

        mediaAssetStateService.markDeletedAfterDestroy(assetId);
    }

    private MediaUploadResponse executeDurableUpload(
            UUID actorId,
            MediaAssetScope scope,
            ValidatedImage validated
    ) {
        Instant now = clock.instant();
        YearMonth ym = YearMonth.from(now.atOffset(ZoneOffset.UTC));
        String folder = buildTargetFolder(scope, ym);
        String leafPublicId = UUID.randomUUID().toString();
        String expectedFullPublicId = folder + "/" + leafPublicId;
        Instant leaseExpiresAt = now.plusSeconds(mediaProperties.getUploadLeaseSeconds());

        MediaAsset reserved = mediaAssetStateService.reserveUploadPending(
                actorId,
                scope,
                expectedFullPublicId,
                leaseExpiresAt
        );

        assertNoActiveTransaction("uploadImage");

        final MediaUploadResult uploadResult;
        try {
            uploadResult = mediaStorageProvider.uploadImage(validated.bytes(), folder, leafPublicId);
        } catch (MediaPublicIdMismatchException mismatchEx) {
            handlePublicIdMismatch(reserved.getId(), scope, expectedFullPublicId, mismatchEx);
            throw mismatchEx;
        } catch (MediaStorageException ex) {
            handleProviderUploadFailure(reserved.getId(), expectedFullPublicId, ex);
            throw ex;
        } catch (RuntimeException ex) {
            // Unknown runtime error may have left an uploaded remote object; retain UPLOAD_PENDING for reconciliation.
            recordPendingNoteSafely(reserved.getId(), summarizeFailure(ex));
            throw new MediaStorageException(
                    MediaStorageErrorKind.UNEXPECTED_RESPONSE,
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "MEDIA_STORAGE_UNAVAILABLE",
                    "Media storage provider failed unexpectedly during upload",
                    ex
            );
        }

        if (!expectedFullPublicId.equals(uploadResult.publicId())) {
            MediaPublicIdMismatchException mismatchEx = new MediaPublicIdMismatchException(
                    "upload",
                    expectedFullPublicId,
                    uploadResult.publicId()
            );
            handlePublicIdMismatch(reserved.getId(), scope, expectedFullPublicId, mismatchEx);
            throw mismatchEx;
        }

        Instant stagedExpiresAt = clock.instant().plus(Duration.ofHours(mediaProperties.getStagedTtlHours()));
        MediaAsset staged;
        try {
            staged = mediaAssetStateService.markStaged(reserved.getId(), uploadResult, stagedExpiresAt);
        } catch (RuntimeException ex) {
            // Do not delete or mask UPLOAD_PENDING here; WP07-D reconciliation inspects Cloudinary by publicId after lease.
            log.error(
                    "Failed to commit STAGED transition after provider upload for assetId={}, publicId={}; preserving UPLOAD_PENDING for reconciliation",
                    reserved.getId(),
                    expectedFullPublicId,
                    ex
            );
            throw ex;
        }

        return new MediaUploadResponse(
                staged.getId(),
                staged.getPublicId(),
                staged.getSecureUrl(),
                staged.getFormat(),
                staged.getWidth(),
                staged.getHeight(),
                staged.getBytes(),
                staged.getAssetScope(),
                staged.getStatus(),
                staged.getStagedExpiresAt()
        );
    }

    private void handleProviderUploadFailure(UUID assetId, String publicId, MediaStorageException ex) {
        if (isDefinitiveNonCreation(ex.getErrorKind())) {
            try {
                mediaAssetStateService.markUploadRejectedDefinitively(assetId, summarizeFailure(ex));
            } catch (RuntimeException dbEx) {
                log.warn("Failed to mark rejected UPLOAD_PENDING assetId={} (publicId={}) as DELETED: {}",
                        assetId, publicId, dbEx.getMessage());
            }
            return;
        }

        log.warn(
                "Ambiguous provider outcome during upload ({}) for assetId={}, publicId={}; preserving UPLOAD_PENDING for reconciliation",
                ex.getErrorKind(),
                assetId,
                publicId
        );
        recordPendingNoteSafely(assetId, summarizeFailure(ex));
    }

    private void handlePublicIdMismatch(
            UUID assetId,
            MediaAssetScope scope,
            String expectedPublicId,
            MediaPublicIdMismatchException mismatchEx
    ) {
        assertNoActiveTransaction("compensateMismatchedUpload");

        String reportedPublicId = normalizeNullableId(mismatchEx.getProviderReportedPublicId());
        Instant now = clock.instant();

        if (reportedPublicId == null) {
            log.warn(
                    "Provider upload returned empty/missing public_id for assetId={}, expectedPublicId={}; retaining UPLOAD_PENDING",
                    assetId,
                    expectedPublicId
            );
            recordMismatchRecoverySafely(
                    assetId,
                    MediaMismatchRecoveryDetails.forPublicIdMismatch(
                            expectedPublicId,
                            null,
                            false,
                            MediaMismatchRecoveryDetails.STATUS_SKIPPED_MISSING_ACTUAL_ID,
                            mismatchEx.getErrorCode(),
                            now
                    ).toJson()
            );
            return;
        }

        boolean withinNamespace = isWithinConfiguredScopeNamespace(reportedPublicId, scope);
        if (!withinNamespace) {
            log.warn(
                    "Skipping compensation destroy for assetId={}, expectedPublicId={}: provider-reported public_id is outside configured {} namespace; retaining UPLOAD_PENDING",
                    assetId,
                    expectedPublicId,
                    scope
            );
            recordMismatchRecoverySafely(
                    assetId,
                    MediaMismatchRecoveryDetails.forPublicIdMismatch(
                            expectedPublicId,
                            reportedPublicId,
                            false,
                            MediaMismatchRecoveryDetails.STATUS_SKIPPED_OUTSIDE_NAMESPACE,
                            "COMPENSATION_SKIPPED_OUTSIDE_NAMESPACE",
                            now
                    ).toJson()
            );
            return;
        }

        if (mediaAssetStateService.isPublicIdClaimedByAnotherAsset(reportedPublicId, assetId)) {
            log.warn(
                    "Skipping compensation destroy for assetId={}, expectedPublicId={}: provider-reported public_id matches another non-deleted media asset; retaining UPLOAD_PENDING",
                    assetId,
                    expectedPublicId
            );
            recordMismatchRecoverySafely(
                    assetId,
                    MediaMismatchRecoveryDetails.forPublicIdMismatch(
                            expectedPublicId,
                            reportedPublicId,
                            true,
                            MediaMismatchRecoveryDetails.STATUS_SKIPPED_COLLIDES_WITH_EXISTING_ASSET,
                            "COMPENSATION_SKIPPED_EXISTING_ASSET_COLLISION",
                            now
                    ).toJson()
            );
            return;
        }

        try {
            MediaDeleteResult compensationResult = mediaStorageProvider.destroyImage(reportedPublicId);
            if (compensationResult.deleted()) {
                String completedAudit = MediaMismatchRecoveryDetails.forPublicIdMismatch(
                        expectedPublicId,
                        reportedPublicId,
                        true,
                        MediaMismatchRecoveryDetails.STATUS_DESTROY_SUCCEEDED,
                        "COMPENSATION_DESTROYED_ACTUAL_PUBLIC_ID",
                        clock.instant()
                ).toJson();
                markMismatchCompensatedDeletedSafely(assetId, clock.instant(), completedAudit);
                log.warn(
                        "Compensated mismatched upload for assetId={}, expectedPublicId={}: actual provider public_id destroyed",
                        assetId,
                        expectedPublicId
                );
                return;
            }

            // Provider returned "not found" or unconfirmed status on reported actual public_id; never assume deleted.
            log.warn(
                    "Compensation destroy did not confirm deletion of provider-reported public_id for assetId={}, expectedPublicId={}; retaining UPLOAD_PENDING",
                    assetId,
                    expectedPublicId
            );
            recordMismatchRecoverySafely(
                    assetId,
                    MediaMismatchRecoveryDetails.forPublicIdMismatch(
                            expectedPublicId,
                            reportedPublicId,
                            true,
                            MediaMismatchRecoveryDetails.STATUS_DESTROY_RETURNED_NOT_FOUND,
                            "COMPENSATION_NOT_FOUND",
                            clock.instant()
                    ).toJson()
            );
        } catch (MediaStorageException compEx) {
            log.warn(
                    "Compensation destroy failed ({}) for assetId={}, expectedPublicId={}; retaining UPLOAD_PENDING with durable recovery record",
                    compEx.getErrorCode(),
                    assetId,
                    expectedPublicId
            );
            recordMismatchRecoverySafely(
                    assetId,
                    MediaMismatchRecoveryDetails.forPublicIdMismatch(
                            expectedPublicId,
                            reportedPublicId,
                            true,
                            MediaMismatchRecoveryDetails.STATUS_DESTROY_FAILED,
                            compEx.getErrorCode(),
                            clock.instant()
                    ).toJson()
            );
        } catch (RuntimeException compEx) {
            log.warn(
                    "Compensation destroy failed unexpectedly ({}) for assetId={}, expectedPublicId={}; retaining UPLOAD_PENDING with durable recovery record",
                    compEx.getClass().getSimpleName(),
                    assetId,
                    expectedPublicId
            );
            recordMismatchRecoverySafely(
                    assetId,
                    MediaMismatchRecoveryDetails.forPublicIdMismatch(
                            expectedPublicId,
                            reportedPublicId,
                            true,
                            MediaMismatchRecoveryDetails.STATUS_DESTROY_FAILED,
                            compEx.getClass().getSimpleName(),
                            clock.instant()
                    ).toJson()
            );
        }
    }

    private void recordMismatchRecoverySafely(UUID assetId, String structuredJson) {
        try {
            mediaAssetStateService.recordUploadMismatchRecovery(assetId, structuredJson);
        } catch (RuntimeException dbEx) {
            log.warn("Failed to persist mismatch recovery record on UPLOAD_PENDING assetId={}: {}", assetId, dbEx.getMessage());
        }
    }

    private void markMismatchCompensatedDeletedSafely(UUID assetId, Instant deletedAt, String structuredAudit) {
        try {
            mediaAssetStateService.markUploadMismatchCompensatedDeleted(assetId, deletedAt, structuredAudit);
        } catch (RuntimeException dbEx) {
            log.warn("Failed to mark compensated mismatch assetId={} as DELETED: {}", assetId, dbEx.getMessage());
        }
    }

    private boolean isWithinConfiguredScopeNamespace(String publicId, MediaAssetScope scope) {
        if (publicId == null
                || publicId.isBlank()
                || publicId.length() > MAX_PUBLIC_ID_LENGTH
                || publicId.contains("..")
                || publicId.contains("//")
                || publicId.endsWith("/")
                || !SAFE_COMPENSABLE_PUBLIC_ID.matcher(publicId).matches()) {
            return false;
        }
        String requiredPrefix = mediaProperties.getNormalizedRootFolder() + "/" + scopeSegment(scope) + "/";
        return publicId.startsWith(requiredPrefix) && publicId.length() > requiredPrefix.length();
    }

    private static String normalizeNullableId(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String scopeSegment(MediaAssetScope scope) {
        return switch (scope) {
            case RECIPE_IMAGE -> "recipes";
            case CATEGORY_IMAGE -> "categories";
            case INGREDIENT_IMAGE -> "ingredients";
            case COMMUNITY_POST_IMAGE -> "community";
        };
    }

    private static boolean isDefinitiveNonCreation(MediaStorageErrorKind errorKind) {
        return switch (errorKind) {
            case DISABLED, INVALID_CONFIGURATION, AUTHENTICATION_ERROR, INVALID_REQUEST, RATE_LIMITED -> true;
            case TIMEOUT, IO_ERROR, UPSTREAM_SERVER_ERROR, UNEXPECTED_RESPONSE -> false;
        };
    }

    private void recordPendingNoteSafely(UUID assetId, String errorSummary) {
        try {
            mediaAssetStateService.recordUploadPendingNote(assetId, errorSummary);
        } catch (RuntimeException dbEx) {
            log.warn("Failed to persist failure note on UPLOAD_PENDING assetId={}: {}", assetId, dbEx.getMessage());
        }
    }

    private void recordDiscardFailureSafely(UUID assetId, Instant nextRetryAt, String errorSummary) {
        try {
            mediaAssetStateService.recordDeleteRetryFailure(
                    assetId,
                    nextRetryAt,
                    errorSummary,
                    MAX_DELETE_ATTEMPTS_ON_DISCARD
            );
        } catch (RuntimeException dbEx) {
            log.warn("Failed to persist DELETE_PENDING retry metadata for assetId={}: {}", assetId, dbEx.getMessage());
        }
    }

    private String buildTargetFolder(MediaAssetScope scope, YearMonth ym) {
        String scopeSegment = scopeSegment(scope);
        return mediaProperties.getNormalizedRootFolder()
                + "/" + scopeSegment
                + "/" + String.format("%04d/%02d", ym.getYear(), ym.getMonthValue());
    }

    private static void requireActorAndScopePermission(UUID actorId, boolean isAdmin, MediaAssetScope scope) {
        if (actorId == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        if (scope == null) {
            throw new BadRequestException("INVALID_MEDIA_SCOPE", "Media upload scope must not be null");
        }
        if (!isAdmin && scope != MediaAssetScope.RECIPE_IMAGE && scope != MediaAssetScope.COMMUNITY_POST_IMAGE) {
            throw new ForbiddenException(
                    "MEDIA_SCOPE_FORBIDDEN",
                    "Only administrators may upload " + scope.name() + " assets"
            );
        }
    }

    private static void assertNoActiveTransaction(String operation) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException(
                    "External media storage call '" + operation + "' must not execute inside an active DB transaction"
            );
        }
    }

    private static String summarizeFailure(Throwable ex) {
        String errorCode = ex instanceof MediaStorageException mse ? mse.getErrorCode() : ex.getClass().getSimpleName();
        String msg = ex.getMessage();
        if (msg == null || msg.isBlank()) {
            return errorCode;
        }
        String combined = errorCode + ": " + msg.trim();
        return combined.length() > 300 ? combined.substring(0, 300) + "..." : combined;
    }
}
