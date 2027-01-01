package com.cookly.media.service;

import com.cookly.media.config.MediaProperties;
import com.cookly.media.entity.MediaAssetScope;
import com.cookly.media.provider.MediaDeleteResult;
import com.cookly.media.provider.MediaStorageException;
import com.cookly.media.provider.MediaStorageProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Durable outbox & reconciliation coordinator executed outside database transactions
 * ({@code Propagation.NOT_SUPPORTED}). Every batch claim, retry update, and deletion completion
 * delegates to short {@code REQUIRES_NEW} transactions in {@link MediaAssetLifecycleStateService}.
 */
@Service
public class MediaAssetLifecycleServiceImpl implements MediaAssetLifecycleService {

    private static final Logger log = LoggerFactory.getLogger(MediaAssetLifecycleServiceImpl.class);

    private static final int MAX_PUBLIC_ID_LENGTH = 255;
    private static final Pattern SAFE_PUBLIC_ID = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9/_-]{0,254}$");
    private static final Pattern SIGNATURE_SCRUB_PATTERN =
            Pattern.compile("(?i)(api_secret|api_key|signature)=[^&\\s,]+");
    private static final Pattern CLOUDINARY_URI_SCRUB_PATTERN =
            Pattern.compile("(?i)cloudinary://[^\\s]+");

    private final MediaProperties mediaProperties;
    private final MediaAssetLifecycleStateService stateService;
    private final MediaStorageProvider mediaStorageProvider;
    private final Clock clock;

    public MediaAssetLifecycleServiceImpl(
            MediaProperties mediaProperties,
            MediaAssetLifecycleStateService stateService,
            MediaStorageProvider mediaStorageProvider,
            Clock clock
    ) {
        this.mediaProperties = Objects.requireNonNull(mediaProperties, "mediaProperties must not be null");
        this.stateService = Objects.requireNonNull(stateService, "stateService must not be null");
        this.mediaStorageProvider = Objects.requireNonNull(mediaStorageProvider, "mediaStorageProvider must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public MediaCleanupCycleResult runCleanupCycle() {
        MediaProperties.CleanupProperties cleanup = mediaProperties.getCleanup();
        if (!cleanup.isEnabled()) {
            return MediaCleanupCycleResult.disabled();
        }
        assertNoActiveTransaction("runCleanupCycle");

        int batchSize = cleanup.getBatchSize();

        // 1. Reconcile expired UPLOAD_PENDING records
        MediaAssetLifecycleStateService.ClaimBatchResult<MediaAssetLifecycleStateService.UploadRecoveryTask> uploadClaim =
                stateService.claimDueUploadPendingBatch(batchSize);
        int uploadProcessed = 0;
        int uploadDeleted = 0;
        if (uploadClaim.lockAcquired()) {
            for (MediaAssetLifecycleStateService.UploadRecoveryTask task : uploadClaim.items()) {
                uploadProcessed++;
                if (processUploadRecoveryTask(task, cleanup.getUploadRecoveryGraceSeconds())) {
                    uploadDeleted++;
                }
            }
        }

        // 2. Transition expired STAGED records -> DELETE_PENDING (and destroy immediately if delay=0)
        MediaAssetLifecycleStateService.StagedClaimResult stagedClaim =
                stateService.claimDueStagedExpiredBatch(batchSize);
        int stagedImmediateDeleted = 0;
        int deleteFailedCount = 0;
        if (stagedClaim.lockAcquired()) {
            for (MediaAssetLifecycleStateService.DeleteTask task : stagedClaim.immediateDeleteTasks()) {
                DeleteExecutionOutcome outcome = executeSingleDeleteTask(task);
                if (outcome == DeleteExecutionOutcome.DELETED) {
                    stagedImmediateDeleted++;
                } else if (outcome == DeleteExecutionOutcome.MOVED_TO_DELETE_FAILED) {
                    deleteFailedCount++;
                }
            }
        }

        // 3. Process due DELETE_PENDING records
        MediaAssetLifecycleStateService.ClaimBatchResult<MediaAssetLifecycleStateService.DeleteTask> deleteClaim =
                stateService.claimDueDeletePendingBatch(batchSize);
        int deleteProcessed = 0;
        int deleteSucceeded = 0;
        if (deleteClaim.lockAcquired()) {
            for (MediaAssetLifecycleStateService.DeleteTask task : deleteClaim.items()) {
                deleteProcessed++;
                DeleteExecutionOutcome outcome = executeSingleDeleteTask(task);
                if (outcome == DeleteExecutionOutcome.DELETED) {
                    deleteSucceeded++;
                } else if (outcome == DeleteExecutionOutcome.MOVED_TO_DELETE_FAILED) {
                    deleteFailedCount++;
                }
            }
        }

        return new MediaCleanupCycleResult(
                true,
                uploadClaim.lockAcquired(),
                uploadProcessed,
                uploadDeleted,
                stagedClaim.lockAcquired(),
                stagedClaim.transitionedCount(),
                stagedImmediateDeleted,
                deleteClaim.lockAcquired(),
                deleteProcessed,
                deleteSucceeded,
                deleteFailedCount
        );
    }

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void processSpecificDeletePendingAssets(Collection<UUID> assetIds) {
        if (assetIds == null || assetIds.isEmpty()) {
            return;
        }
        assertNoActiveTransaction("processSpecificDeletePendingAssets");
        List<MediaAssetLifecycleStateService.DeleteTask> tasks =
                stateService.claimSpecificDeletePendingAssets(assetIds);
        for (MediaAssetLifecycleStateService.DeleteTask task : tasks) {
            executeSingleDeleteTask(task);
        }
    }

    private boolean processUploadRecoveryTask(
            MediaAssetLifecycleStateService.UploadRecoveryTask task,
            int uploadRecoveryGraceSeconds
    ) {
        assertNoActiveTransaction("uploadPendingRecovery");

        // Handle explicit structured public_id mismatch recovery first
        if (task.mismatchDetails() != null) {
            return reconcileMismatchUploadPending(task, uploadRecoveryGraceSeconds);
        }

        // Malformed recovery JSON: never trust untrusted reported IDs or log raw last_error;
        // reconcile only the server-generated expectedPublicId with full safety checks.
        if (task.malformedRecoveryPayload()) {
            log.warn(
                    "UPLOAD_PENDING assetId={} has malformed recovery metadata; reconciling server expectedPublicId conservatively",
                    task.assetId()
            );
        }

        if (task.expectedPublicIdInUse()) {
            log.warn(
                    "Skipping UPLOAD_PENDING cleanup for assetId={} (expectedPublicId={}) because it is referenced in DB",
                    task.assetId(),
                    task.expectedPublicId()
            );
            stateService.recordUploadRecoveryRetryOrFailed(
                    task.assetId(),
                    "REFERENCED_IN_DB_SKIPPED",
                    true,
                    uploadRecoveryGraceSeconds,
                    true
            );
            return false;
        }

        try {
            MediaDeleteResult result = mediaStorageProvider.destroyImage(task.expectedPublicId());
            if (result.deleted()) {
                stateService.completeUploadRecoveryDeleted(
                        task.assetId(),
                        task.malformedRecoveryPayload() ? "RECONCILED_MALFORMED_METADATA_DESTROYED" : null
                );
                return true;
            }
            if (result.notFound()) {
                // Ambiguous upload: first "not found" after lease must wait a grace/backoff retry before concluding non-creation.
                if (task.priorAttempts() == 0) {
                    stateService.recordUploadRecoveryRetryOrFailed(
                            task.assetId(),
                            "AMBIGUOUS_UPLOAD_NOT_FOUND_AWAITING_GRACE_RETRY",
                            true,
                            Math.max(1L, uploadRecoveryGraceSeconds),
                            true
                    );
                    return false;
                }
                stateService.completeUploadRecoveryDeleted(
                        task.assetId(),
                        task.malformedRecoveryPayload() ? "RECONCILED_MALFORMED_METADATA_NOT_FOUND" : null
                );
                return true;
            }
            stateService.recordUploadRecoveryRetryOrFailed(
                    task.assetId(),
                    "UNEXPECTED_DESTROY_RESULT",
                    false,
                    0L,
                    true
            );
            return false;
        } catch (RuntimeException ex) {
            stateService.recordUploadRecoveryRetryOrFailed(
                    task.assetId(),
                    sanitizeError(ex),
                    false,
                    0L,
                    true
            );
            return false;
        }
    }

    private boolean reconcileMismatchUploadPending(
            MediaAssetLifecycleStateService.UploadRecoveryTask task,
            int uploadRecoveryGraceSeconds
    ) {
        MediaMismatchRecoveryDetails details = task.mismatchDetails();
        String reportedPublicId = details.providerReportedPublicId() != null
                ? details.providerReportedPublicId().trim()
                : null;
        Instant now = clock.instant();

        // No actual provider ID captured in mismatch metadata: handle expectedPublicId cautiously
        if (reportedPublicId == null || reportedPublicId.isEmpty()) {
            if (task.expectedPublicIdInUse()) {
                stateService.escalateUploadPendingToDeleteFailed(
                        task.assetId(),
                        details.withOutcome(
                                MediaMismatchRecoveryDetails.STATUS_DELETE_FAILED_MANUAL_INTERVENTION,
                                "EXPECTED_ID_REFERENCED_IN_DB",
                                now
                        ).toJson()
                );
                return false;
            }
            try {
                MediaDeleteResult res = mediaStorageProvider.destroyImage(task.expectedPublicId());
                if (res.deleted() || (res.notFound() && task.priorAttempts() >= 1)) {
                    stateService.completeUploadRecoveryDeleted(
                            task.assetId(),
                            details.withOutcome(
                                    res.deleted()
                                            ? MediaMismatchRecoveryDetails.STATUS_DESTROY_SUCCEEDED
                                            : MediaMismatchRecoveryDetails.STATUS_DESTROY_RETURNED_NOT_FOUND,
                                    "MISMATCH_EXPECTED_ID_RECONCILED",
                                    clock.instant()
                            ).toJson()
                    );
                    return true;
                }
                stateService.recordUploadRecoveryRetryOrFailed(
                        task.assetId(),
                        details.withOutcome(
                                MediaMismatchRecoveryDetails.STATUS_DESTROY_RETURNED_NOT_FOUND,
                                "AWAITING_GRACE_RETRY_NO_ACTUAL_ID",
                                clock.instant()
                        ).toJson(),
                        true,
                        Math.max(1L, uploadRecoveryGraceSeconds),
                        false
                );
                return false;
            } catch (RuntimeException ex) {
                String code = extractErrorCode(ex);
                stateService.recordUploadRecoveryRetryOrFailed(
                        task.assetId(),
                        details.withOutcome(
                                MediaMismatchRecoveryDetails.STATUS_DESTROY_FAILED,
                                code,
                                clock.instant()
                        ).toJson(),
                        false,
                        0L,
                        false
                );
                return false;
            }
        }

        // Strict namespace, format, reference-checker, and other-asset ownership validation BEFORE any destroy call
        boolean validNamespace = isWithinConfiguredScopeNamespace(reportedPublicId, task.scope());
        if (!validNamespace || task.reportedPublicIdInUse() || task.reportedPublicIdClaimedByOtherAsset()) {
            String status = !validNamespace
                    ? MediaMismatchRecoveryDetails.STATUS_SKIPPED_OUTSIDE_NAMESPACE
                    : MediaMismatchRecoveryDetails.STATUS_SKIPPED_COLLIDES_WITH_EXISTING_ASSET;
            log.warn(
                    "Preserving actual mismatch ID for manual intervention (never calling Cloudinary destroy): assetId={}, reason={}",
                    task.assetId(),
                    status
            );
            stateService.escalateUploadPendingToDeleteFailed(
                    task.assetId(),
                    details.withOutcome(
                            MediaMismatchRecoveryDetails.STATUS_DELETE_FAILED_MANUAL_INTERVENTION,
                            status,
                            now
                    ).toJson()
            );
            return false;
        }

        try {
            MediaDeleteResult actualDestroy = mediaStorageProvider.destroyImage(reportedPublicId);
            if (actualDestroy.deleted()) {
                // Best-effort confirm expectedPublicId too if distinct and unreferenced (ignore failure/not-found safely)
                if (!reportedPublicId.equals(task.expectedPublicId()) && !task.expectedPublicIdInUse()) {
                    try {
                        mediaStorageProvider.destroyImage(task.expectedPublicId());
                    } catch (RuntimeException ignored) {
                        log.debug("Optional cleanup of unused expectedPublicId={} did not complete", task.expectedPublicId());
                    }
                }
                stateService.completeUploadRecoveryDeleted(
                        task.assetId(),
                        details.withOutcome(
                                MediaMismatchRecoveryDetails.STATUS_DESTROY_SUCCEEDED,
                                "SCHEDULER_DESTROYED_ACTUAL_PUBLIC_ID",
                                clock.instant()
                        ).toJson()
                );
                return true;
            }
            if (actualDestroy.notFound()) {
                if (task.priorAttempts() == 0) {
                    stateService.recordUploadRecoveryRetryOrFailed(
                            task.assetId(),
                            details.withOutcome(
                                    MediaMismatchRecoveryDetails.STATUS_DESTROY_RETURNED_NOT_FOUND,
                                    "MISMATCH_ACTUAL_NOT_FOUND_AWAITING_GRACE",
                                    clock.instant()
                            ).toJson(),
                            true,
                            Math.max(1L, uploadRecoveryGraceSeconds),
                            false
                    );
                    return false;
                }
                stateService.completeUploadRecoveryDeleted(
                        task.assetId(),
                        details.withOutcome(
                                MediaMismatchRecoveryDetails.STATUS_DESTROY_RETURNED_NOT_FOUND,
                                "MISMATCH_ACTUAL_NOT_FOUND_CONFIRMED_AFTER_GRACE",
                                clock.instant()
                        ).toJson()
                );
                return true;
            }
            stateService.recordUploadRecoveryRetryOrFailed(
                    task.assetId(),
                    details.withOutcome(
                            MediaMismatchRecoveryDetails.STATUS_DESTROY_FAILED,
                            "UNEXPECTED_DESTROY_RESULT",
                            clock.instant()
                    ).toJson(),
                    false,
                    0L,
                    false
            );
            return false;
        } catch (RuntimeException ex) {
            String errorCode = extractErrorCode(ex);
            stateService.recordUploadRecoveryRetryOrFailed(
                    task.assetId(),
                    details.withOutcome(
                            MediaMismatchRecoveryDetails.STATUS_DESTROY_FAILED,
                            errorCode,
                            clock.instant()
                    ).toJson(),
                    false,
                    0L,
                    false
            );
            return false;
        }
    }

    private DeleteExecutionOutcome executeSingleDeleteTask(MediaAssetLifecycleStateService.DeleteTask task) {
        assertNoActiveTransaction("destroyDeletePendingAsset");

        if (stateService.isPublicIdStillReferenced(task.publicId())) {
            log.warn(
                    "Refusing Cloudinary destroy for DELETE_PENDING assetId={} (publicId={}) because domain reference exists",
                    task.assetId(),
                    task.publicId()
            );
            return DeleteExecutionOutcome.RETRY_SCHEDULED;
        }

        try {
            MediaDeleteResult result = mediaStorageProvider.destroyImage(task.publicId());
            if (result.isCompleted()) {
                stateService.completeDeletePendingSuccess(task.assetId());
                return DeleteExecutionOutcome.DELETED;
            }
            boolean escalated = stateService.recordDeletePendingFailure(
                    task.assetId(),
                    "MEDIA_STORAGE_INVALID_RESPONSE: Unconfirmed delete result"
            );
            return escalated ? DeleteExecutionOutcome.MOVED_TO_DELETE_FAILED : DeleteExecutionOutcome.RETRY_SCHEDULED;
        } catch (RuntimeException ex) {
            boolean escalated = stateService.recordDeletePendingFailure(task.assetId(), sanitizeError(ex));
            return escalated ? DeleteExecutionOutcome.MOVED_TO_DELETE_FAILED : DeleteExecutionOutcome.RETRY_SCHEDULED;
        }
    }

    private boolean isWithinConfiguredScopeNamespace(String publicId, MediaAssetScope scope) {
        if (publicId == null
                || publicId.isBlank()
                || publicId.length() > MAX_PUBLIC_ID_LENGTH
                || publicId.contains("..")
                || publicId.contains("//")
                || publicId.endsWith("/")
                || !SAFE_PUBLIC_ID.matcher(publicId).matches()) {
            return false;
        }
        String requiredPrefix = mediaProperties.getNormalizedRootFolder() + "/" + scopeSegment(scope) + "/";
        return publicId.startsWith(requiredPrefix) && publicId.length() > requiredPrefix.length();
    }

    private String sanitizeError(Throwable ex) {
        String code = extractErrorCode(ex);
        String msg = ex.getMessage();
        if (msg == null || msg.isBlank()) {
            return code;
        }
        String clean = msg.replace('\r', ' ').replace('\n', ' ').trim();
        MediaProperties.CloudinaryProperties creds = mediaProperties.getCloudinary();
        if (creds != null) {
            if (creds.getApiSecret() != null && !creds.getApiSecret().isBlank()) {
                clean = clean.replace(creds.getApiSecret().trim(), "[REDACTED]");
            }
            if (creds.getApiKey() != null && !creds.getApiKey().isBlank()) {
                clean = clean.replace(creds.getApiKey().trim(), "[REDACTED]");
            }
        }
        clean = CLOUDINARY_URI_SCRUB_PATTERN.matcher(clean).replaceAll("[REDACTED_URI]");
        clean = SIGNATURE_SCRUB_PATTERN.matcher(clean).replaceAll("$1=[REDACTED]");
        String combined = code + ": " + clean;
        return combined.length() > 300 ? combined.substring(0, 300) + "..." : combined;
    }

    private static String extractErrorCode(Throwable ex) {
        return ex instanceof MediaStorageException mse ? mse.getErrorCode() : ex.getClass().getSimpleName();
    }

    private static String scopeSegment(MediaAssetScope scope) {
        return switch (scope) {
            case RECIPE_IMAGE -> "recipes";
            case CATEGORY_IMAGE -> "categories";
            case INGREDIENT_IMAGE -> "ingredients";
            case COMMUNITY_POST_IMAGE -> "community";
        };
    }

    private static void assertNoActiveTransaction(String operation) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException(
                    "External media lifecycle call '" + operation + "' must not execute inside an active DB transaction"
            );
        }
    }

    private enum DeleteExecutionOutcome {
        DELETED,
        RETRY_SCHEDULED,
        MOVED_TO_DELETE_FAILED
    }
}
