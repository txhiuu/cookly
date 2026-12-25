package com.cookly.media.service;

import com.cookly.media.config.MediaProperties;
import com.cookly.media.entity.MediaAsset;
import com.cookly.media.entity.MediaAssetScope;
import com.cookly.media.entity.MediaAssetStatus;
import com.cookly.media.repository.MediaAssetRepository;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Short-lived {@code REQUIRES_NEW} transaction boundary for durable cleanup batch claiming and state transitions.
 * Acquires PostgreSQL transaction advisory locks and {@code FOR UPDATE SKIP LOCKED} row locks, bumps leases
 * before commit, and releases all DB locks/connections before any Cloudinary HTTP request executes.
 */
@Service
public class MediaAssetLifecycleStateService {

    private static final Logger log = LoggerFactory.getLogger(MediaAssetLifecycleStateService.class);

    private static final long UPLOAD_PENDING_LOCK_OFFSET = 0L;
    private static final long STAGED_EXPIRED_LOCK_OFFSET = 1L;
    private static final long DELETE_PENDING_LOCK_OFFSET = 2L;

    private final MediaProperties mediaProperties;
    private final MediaAssetRepository mediaAssetRepository;
    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final List<MediaAssetReferenceChecker> referenceCheckers;
    private final Clock clock;
    private final MeterRegistry meterRegistry;

    @Autowired
    public MediaAssetLifecycleStateService(
            MediaProperties mediaProperties,
            MediaAssetRepository mediaAssetRepository,
            NamedParameterJdbcTemplate jdbcTemplate,
            List<MediaAssetReferenceChecker> referenceCheckers,
            Clock clock,
            ObjectProvider<MeterRegistry> meterRegistryProvider
    ) {
        this.mediaProperties = Objects.requireNonNull(mediaProperties, "mediaProperties must not be null");
        this.mediaAssetRepository = Objects.requireNonNull(mediaAssetRepository, "mediaAssetRepository must not be null");
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate must not be null");
        this.referenceCheckers = referenceCheckers == null ? List.of() : List.copyOf(referenceCheckers);
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.meterRegistry = meterRegistryProvider != null ? meterRegistryProvider.getIfAvailable() : null;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public ClaimBatchResult<UploadRecoveryTask> claimDueUploadPendingBatch(int batchSize) {
        MediaProperties.CleanupProperties cleanup = mediaProperties.getCleanup();
        if (!tryAcquireAdvisoryLock(cleanup.getLockKey() + UPLOAD_PENDING_LOCK_OFFSET, cleanup.getLockTimeoutMs())) {
            return ClaimBatchResult.skippedLock();
        }

        Instant now = clock.instant();
        List<MediaAsset> dueRows = mediaAssetRepository.findDueUploadPendingForUpdateSkipLocked(now, batchSize);
        if (dueRows.isEmpty()) {
            return ClaimBatchResult.acquired(List.of());
        }

        Set<String> allIdsToCheck = new LinkedHashSet<>();
        List<MediaMismatchRecoveryDetails.ParsedRecoveryPayload> parsedPayloads = new ArrayList<>(dueRows.size());
        for (MediaAsset row : dueRows) {
            allIdsToCheck.add(row.getPublicId());
            MediaMismatchRecoveryDetails.ParsedRecoveryPayload parsed =
                    MediaMismatchRecoveryDetails.parseForRecovery(row.getLastError());
            parsedPayloads.add(parsed);
            if (parsed instanceof MediaMismatchRecoveryDetails.ParsedRecoveryPayload.Valid(MediaMismatchRecoveryDetails details)) {
                if (details.providerReportedPublicId() != null && !details.providerReportedPublicId().isBlank()) {
                    allIdsToCheck.add(details.providerReportedPublicId().trim());
                }
            }
        }
        Set<String> referencedInModules = findAllReferencedPublicIds(allIdsToCheck);

        Instant leaseExpiry = now.plusSeconds(cleanup.getSchedulerLeaseSeconds());
        List<UploadRecoveryTask> tasks = new ArrayList<>(dueRows.size());
        List<MediaAsset> modified = new ArrayList<>(dueRows.size());

        for (int i = 0; i < dueRows.size(); i++) {
            MediaAsset row = dueRows.get(i);
            MediaMismatchRecoveryDetails.ParsedRecoveryPayload parsed = parsedPayloads.get(i);

            boolean expectedInUse = referencedInModules.contains(row.getPublicId());
            int priorAttempts = row.getDeleteAttempts();

            MediaMismatchRecoveryDetails mismatchDetails = null;
            boolean malformedPayload = false;
            boolean reportedInUse = false;
            boolean reportedClaimedByOtherAsset = false;

            if (parsed instanceof MediaMismatchRecoveryDetails.ParsedRecoveryPayload.Valid(MediaMismatchRecoveryDetails valid)) {
                mismatchDetails = valid;
                String reportedId = valid.providerReportedPublicId();
                if (reportedId != null && !reportedId.isBlank()) {
                    String trimmedReported = reportedId.trim();
                    reportedInUse = referencedInModules.contains(trimmedReported);
                    reportedClaimedByOtherAsset = mediaAssetRepository.existsByPublicIdAndIdNotAndStatusNot(
                            trimmedReported,
                            row.getId(),
                            MediaAssetStatus.DELETED
                    );
                }
            } else if (parsed instanceof MediaMismatchRecoveryDetails.ParsedRecoveryPayload.Malformed) {
                malformedPayload = true;
            }

            row.extendUploadRecoveryLease(leaseExpiry);
            modified.add(row);
            tasks.add(new UploadRecoveryTask(
                    row.getId(),
                    row.getPublicId(),
                    row.getAssetScope(),
                    priorAttempts,
                    expectedInUse,
                    malformedPayload,
                    mismatchDetails,
                    reportedInUse,
                    reportedClaimedByOtherAsset
            ));
        }

        mediaAssetRepository.saveAllAndFlush(modified);
        return ClaimBatchResult.acquired(tasks);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public StagedClaimResult claimDueStagedExpiredBatch(int batchSize) {
        MediaProperties.CleanupProperties cleanup = mediaProperties.getCleanup();
        if (!tryAcquireAdvisoryLock(cleanup.getLockKey() + STAGED_EXPIRED_LOCK_OFFSET, cleanup.getLockTimeoutMs())) {
            return new StagedClaimResult(false, 0, List.of());
        }

        Instant now = clock.instant();
        List<MediaAsset> dueRows = mediaAssetRepository.findDueStagedExpiredForUpdateSkipLocked(now, batchSize);
        if (dueRows.isEmpty()) {
            return new StagedClaimResult(true, 0, List.of());
        }

        List<String> candidatePublicIds = dueRows.stream().map(MediaAsset::getPublicId).toList();
        Set<String> referencedInModules = findAllReferencedPublicIds(candidatePublicIds);

        boolean immediateDestroy = cleanup.getStagedCleanupDelaySeconds() == 0;
        Instant nextAttemptAt = immediateDestroy
                ? now.plusSeconds(cleanup.getSchedulerLeaseSeconds())
                : now.plusSeconds(cleanup.getStagedCleanupDelaySeconds());

        List<MediaAsset> transitioned = new ArrayList<>();
        List<DeleteTask> immediateTasks = new ArrayList<>();
        for (MediaAsset row : dueRows) {
            if (row.getStatus() != MediaAssetStatus.STAGED) {
                continue;
            }
            if (referencedInModules.contains(row.getPublicId())) {
                log.warn(
                        "Skipping expiry cleanup for STAGED assetId={} (publicId={}) because it is still referenced in database",
                        row.getId(),
                        row.getPublicId()
                );
                continue;
            }
            row.markDeletePendingFromStagedExpiry(nextAttemptAt);
            transitioned.add(row);
            if (immediateDestroy) {
                immediateTasks.add(new DeleteTask(row.getId(), row.getPublicId(), row.getDeleteAttempts()));
            }
        }

        if (!transitioned.isEmpty()) {
            mediaAssetRepository.saveAllAndFlush(transitioned);
        }
        return new StagedClaimResult(true, transitioned.size(), immediateTasks);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public ClaimBatchResult<DeleteTask> claimDueDeletePendingBatch(int batchSize) {
        MediaProperties.CleanupProperties cleanup = mediaProperties.getCleanup();
        if (!tryAcquireAdvisoryLock(cleanup.getLockKey() + DELETE_PENDING_LOCK_OFFSET, cleanup.getLockTimeoutMs())) {
            return ClaimBatchResult.skippedLock();
        }

        Instant now = clock.instant();
        List<MediaAsset> dueRows = mediaAssetRepository.findDueDeletePendingForUpdateSkipLocked(now, batchSize);
        return claimDeleteRowsLocked(dueRows, now, cleanup.getSchedulerLeaseSeconds());
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public List<DeleteTask> claimSpecificDeletePendingAssets(Collection<UUID> assetIds) {
        if (assetIds == null || assetIds.isEmpty()) {
            return List.of();
        }
        MediaProperties.CleanupProperties cleanup = mediaProperties.getCleanup();
        Instant now = clock.instant();
        List<MediaAsset> rows = mediaAssetRepository.findSpecificDueDeletePendingForUpdateSkipLocked(assetIds, now);
        return claimDeleteRowsLocked(rows, now, cleanup.getSchedulerLeaseSeconds()).items();
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean isPublicIdStillReferenced(String publicId) {
        return !findAllReferencedPublicIds(List.of(publicId)).isEmpty();
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void completeDeletePendingSuccess(UUID assetId) {
        mediaAssetRepository.findByIdForUpdate(assetId).ifPresent(asset -> {
            if (asset.getStatus() == MediaAssetStatus.DELETE_PENDING) {
                asset.markDeleted(clock.instant());
                mediaAssetRepository.saveAndFlush(asset);
            }
        });
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean recordDeletePendingFailure(UUID assetId, String safeErrorSummary) {
        MediaProperties.CleanupProperties cleanup = mediaProperties.getCleanup();
        MediaAsset asset = mediaAssetRepository.findByIdForUpdate(assetId).orElse(null);
        if (asset == null || asset.getStatus() != MediaAssetStatus.DELETE_PENDING) {
            return false;
        }
        Instant now = clock.instant();
        int nextAttemptNumber = asset.getDeleteAttempts() + 1;
        Instant nextAttemptAt = now.plusSeconds(computeBackoffSeconds(
                cleanup.getDeleteBackoffBaseSeconds(),
                nextAttemptNumber
        ));
        asset.recordDeleteRetryFailure(nextAttemptAt, safeErrorSummary, cleanup.getMaxDeleteAttempts());
        mediaAssetRepository.saveAndFlush(asset);
        if (asset.getStatus() == MediaAssetStatus.DELETE_FAILED) {
            recordDeleteFailedMetric();
            log.error(
                    "Media asset transitioned to DELETE_FAILED after {} delete attempt(s): assetId={}, publicId={}",
                    asset.getDeleteAttempts(),
                    asset.getId(),
                    asset.getPublicId()
            );
            return true;
        }
        return false;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void completeUploadRecoveryDeleted(UUID assetId, String optionalStructuredAuditNote) {
        mediaAssetRepository.findByIdForUpdate(assetId).ifPresent(asset -> {
            if (asset.getStatus() == MediaAssetStatus.UPLOAD_PENDING) {
                asset.markUploadReconciledDeleted(clock.instant(), optionalStructuredAuditNote);
                mediaAssetRepository.saveAndFlush(asset);
            }
        });
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean recordUploadRecoveryRetryOrFailed(
            UUID assetId,
            String updatedStructuredOrSafeNote,
            boolean forceDelaySeconds,
            long minDelaySeconds,
            boolean allowPreserveStructuredError
    ) {
        MediaProperties.CleanupProperties cleanup = mediaProperties.getCleanup();
        MediaAsset asset = mediaAssetRepository.findByIdForUpdate(assetId).orElse(null);
        if (asset == null || asset.getStatus() != MediaAssetStatus.UPLOAD_PENDING) {
            return false;
        }
        Instant now = clock.instant();
        int nextAttemptNumber = asset.getDeleteAttempts() + 1;
        long backoffSeconds = computeBackoffSeconds(cleanup.getDeleteBackoffBaseSeconds(), nextAttemptNumber);
        long effectiveDelay = forceDelaySeconds ? Math.max(backoffSeconds, minDelaySeconds) : backoffSeconds;
        Instant nextAttemptAt = now.plusSeconds(effectiveDelay);

        asset.recordUploadRecoveryRetry(
                nextAttemptAt,
                updatedStructuredOrSafeNote,
                cleanup.getMaxDeleteAttempts(),
                allowPreserveStructuredError
        );
        mediaAssetRepository.saveAndFlush(asset);
        if (asset.getStatus() == MediaAssetStatus.DELETE_FAILED) {
            recordDeleteFailedMetric();
            log.error(
                    "UPLOAD_PENDING recovery exhausted retries and moved to DELETE_FAILED: assetId={}, publicId={}",
                    asset.getId(),
                    asset.getPublicId()
            );
            return true;
        }
        return false;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void escalateUploadPendingToDeleteFailed(UUID assetId, String updatedStructuredError) {
        mediaAssetRepository.findByIdForUpdate(assetId).ifPresent(asset -> {
            if (asset.getStatus() == MediaAssetStatus.UPLOAD_PENDING) {
                asset.markDeleteFailedFromPendingRecovery(updatedStructuredError);
                mediaAssetRepository.saveAndFlush(asset);
                recordDeleteFailedMetric();
                log.warn(
                        "Escalated UPLOAD_PENDING asset to DELETE_FAILED for manual recovery: assetId={}, publicId={}",
                        asset.getId(),
                        asset.getPublicId()
                );
            }
        });
    }

    private ClaimBatchResult<DeleteTask> claimDeleteRowsLocked(
            List<MediaAsset> dueRows,
            Instant now,
            int schedulerLeaseSeconds
    ) {
        if (dueRows.isEmpty()) {
            return ClaimBatchResult.acquired(List.of());
        }
        List<String> publicIds = dueRows.stream().map(MediaAsset::getPublicId).toList();
        Set<String> referenced = findAllReferencedPublicIds(publicIds);

        Instant leaseExpiry = now.plusSeconds(schedulerLeaseSeconds);
        List<MediaAsset> leased = new ArrayList<>();
        List<DeleteTask> tasks = new ArrayList<>();

        for (MediaAsset row : dueRows) {
            if (row.getStatus() != MediaAssetStatus.DELETE_PENDING) {
                continue;
            }
            if (referenced.contains(row.getPublicId())) {
                log.warn(
                        "Refusing DELETE_PENDING destroy for assetId={} (publicId={}) because active domain reference exists",
                        row.getId(),
                        row.getPublicId()
                );
                row.extendDeleteClaimLease(leaseExpiry);
                leased.add(row);
                continue;
            }
            row.extendDeleteClaimLease(leaseExpiry);
            leased.add(row);
            tasks.add(new DeleteTask(row.getId(), row.getPublicId(), row.getDeleteAttempts()));
        }

        if (!leased.isEmpty()) {
            mediaAssetRepository.saveAllAndFlush(leased);
        }
        return ClaimBatchResult.acquired(tasks);
    }

    private boolean tryAcquireAdvisoryLock(long advisoryLockKey, long lockTimeoutMs) {
        Boolean acquired = jdbcTemplate.queryForObject(
                "SELECT pg_try_advisory_xact_lock(:lockKey)",
                new MapSqlParameterSource("lockKey", advisoryLockKey),
                Boolean.class
        );
        if (!Boolean.TRUE.equals(acquired)) {
            return false;
        }
        long clampedTimeout = Math.max(100L, Math.min(60_000L, lockTimeoutMs));
        jdbcTemplate.getJdbcTemplate().execute("SET LOCAL lock_timeout = '" + clampedTimeout + "ms'");
        return true;
    }

    private Set<String> findAllReferencedPublicIds(Collection<String> publicIds) {
        if (publicIds == null || publicIds.isEmpty() || referenceCheckers.isEmpty()) {
            return Set.of();
        }
        Set<String> inUse = new LinkedHashSet<>();
        for (MediaAssetReferenceChecker checker : referenceCheckers) {
            inUse.addAll(checker.findPublicIdsInUse(publicIds));
        }
        return inUse;
    }

    private static long computeBackoffSeconds(int baseSeconds, int attemptNumber) {
        int shift = Math.max(0, Math.min(attemptNumber - 1, 10));
        long multiplier = 1L << shift;
        long raw = Math.multiplyExact((long) Math.max(1, baseSeconds), multiplier);
        return Math.min(3600L, raw);
    }

    private void recordDeleteFailedMetric() {
        if (meterRegistry == null) {
            return;
        }
        try {
            meterRegistry.counter("cookly.media.cleanup.delete_failed").increment();
        } catch (RuntimeException ex) {
            log.debug("Failed to record media cleanup metric: {}", ex.getMessage());
        }
    }

    public record ClaimBatchResult<T>(boolean lockAcquired, List<T> items) {
        public static <T> ClaimBatchResult<T> skippedLock() {
            return new ClaimBatchResult<>(false, List.of());
        }

        public static <T> ClaimBatchResult<T> acquired(List<T> items) {
            return new ClaimBatchResult<>(true, List.copyOf(items));
        }
    }

    public record StagedClaimResult(boolean lockAcquired, int transitionedCount, List<DeleteTask> immediateDeleteTasks) {
    }

    public record DeleteTask(UUID assetId, String publicId, int priorDeleteAttempts) {
    }

    public record UploadRecoveryTask(
            UUID assetId,
            String expectedPublicId,
            MediaAssetScope scope,
            int priorAttempts,
            boolean expectedPublicIdInUse,
            boolean malformedRecoveryPayload,
            MediaMismatchRecoveryDetails mismatchDetails,
            boolean reportedPublicIdInUse,
            boolean reportedPublicIdClaimedByOtherAsset
    ) {
    }
}
