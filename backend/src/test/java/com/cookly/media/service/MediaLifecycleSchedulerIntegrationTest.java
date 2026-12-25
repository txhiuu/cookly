package com.cookly.media.service;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.cookly.media.config.MediaProperties;
import com.cookly.media.entity.MediaAsset;
import com.cookly.media.entity.MediaAssetScope;
import com.cookly.media.entity.MediaAssetStatus;
import com.cookly.media.provider.MediaDeleteResult;
import com.cookly.media.provider.MediaStorageErrorKind;
import com.cookly.media.provider.MediaStorageException;
import com.cookly.media.provider.MediaStorageProvider;
import com.cookly.media.repository.MediaAssetRepository;
import com.cookly.user.dto.CreateUserRequest;
import com.cookly.user.dto.UserResponse;
import com.cookly.user.service.UserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest(properties = {
        "app.media.cleanup.enabled=true",
        "app.media.cleanup.trigger-after-commit=false",
        "app.media.cleanup.initial-delay-ms=600000",
        "app.media.cleanup.fixed-delay-ms=600000",
        "app.media.cleanup.batch-size=3",
        "app.media.cleanup.upload-recovery-grace-seconds=5",
        "app.media.cleanup.staged-cleanup-delay-seconds=0",
        "app.media.cleanup.delete-backoff-base-seconds=2",
        "app.media.cleanup.max-delete-attempts=3",
        "app.media.cleanup.scheduler-lease-seconds=90",
        "app.media.cleanup.failure-log-cooldown-seconds=60"
})
@ActiveProfiles("test")
class MediaLifecycleSchedulerIntegrationTest {

    @Autowired
    private MediaAssetLifecycleService lifecycleService;

    @Autowired
    private MediaCleanupScheduler mediaCleanupScheduler;

    @Autowired
    private MediaProperties mediaProperties;

    @Autowired
    private MediaAssetRepository mediaAssetRepository;

    @Autowired
    private UserService userService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @MockitoBean
    private MediaStorageProvider mediaStorageProvider;

    private final List<UUID> createdMediaIds = new CopyOnWriteArrayList<>();
    private final List<UUID> createdUserIds = new CopyOnWriteArrayList<>();

    private boolean originalCleanupEnabled;
    private int originalBatchSize;
    private int originalStagedDelay;
    private int originalMaxAttempts;
    private String originalApiSecret;
    private String originalApiKey;

    @BeforeEach
    void captureConfig() {
        MediaProperties.CleanupProperties cleanup = mediaProperties.getCleanup();
        originalCleanupEnabled = cleanup.isEnabled();
        originalBatchSize = cleanup.getBatchSize();
        originalStagedDelay = cleanup.getStagedCleanupDelaySeconds();
        originalMaxAttempts = cleanup.getMaxDeleteAttempts();
        originalApiSecret = mediaProperties.getCloudinary().getApiSecret();
        originalApiKey = mediaProperties.getCloudinary().getApiKey();
        cleanup.setEnabled(true);
        cleanup.setBatchSize(10);
        cleanup.setStagedCleanupDelaySeconds(0);
        cleanup.setMaxDeleteAttempts(3);
    }

    @AfterEach
    void restoreConfigAndCleanDb() {
        reset(mediaStorageProvider);
        MediaProperties.CleanupProperties cleanup = mediaProperties.getCleanup();
        cleanup.setEnabled(originalCleanupEnabled);
        cleanup.setBatchSize(originalBatchSize);
        cleanup.setStagedCleanupDelaySeconds(originalStagedDelay);
        cleanup.setMaxDeleteAttempts(originalMaxAttempts);
        mediaProperties.getCloudinary().setApiSecret(originalApiSecret);
        mediaProperties.getCloudinary().setApiKey(originalApiKey);

        transactionTemplate.executeWithoutResult(status -> {
            for (UUID mediaId : createdMediaIds) {
                jdbcTemplate.update("DELETE FROM media_assets WHERE id = ?", mediaId);
            }
            for (UUID userId : createdUserIds) {
                jdbcTemplate.update("DELETE FROM user_roles WHERE user_id = ?", userId);
                jdbcTemplate.update("DELETE FROM users WHERE id = ?", userId);
            }
        });
        createdMediaIds.clear();
        createdUserIds.clear();
    }

    @Test
    void shouldReconcileUploadPendingSuccessAmbiguousNotFoundMismatchAndMalformedJsonSafely() {
        UUID ownerId = createUser("wp07d.sched.upload@cookly.vn");
        assertThat(mediaCleanupScheduler).isNotNull();

        String expiredUploadPub = "cookly/test/recipes/2026/12/up-expired";
        String ambiguousPub = "cookly/test/recipes/2026/12/up-ambiguous";
        String expectedMismatchPub = "cookly/test/recipes/2026/12/up-mismatch-exp";
        String actualMismatchWithinNsPub = "cookly/test/recipes/2026/12/up-mismatch-actual";
        String malformedPub = "cookly/test/recipes/2026/12/up-malformed";
        String outsideNsExpectedPub = "cookly/test/recipes/2026/12/up-out-exp";
        String outsideNsActualPub = "other-tenant/recipes/steal-me";
        String collisionExpectedPub = "cookly/test/recipes/2026/12/up-col-exp";
        String existingAttachedPub = "cookly/test/recipes/2026/12/existing-attached";

        String untrustedSentinel = "RAW_MALFORMED_SECRET_NEVER_LOG_XYZ_12345";

        MediaAsset expiredAsset = seedUploadPending(expiredUploadPub, ownerId, Instant.now().minusSeconds(30), null);
        MediaAsset ambiguousAsset = seedUploadPending(ambiguousPub, ownerId, Instant.now().minusSeconds(30), null);

        String validMismatchJson = MediaMismatchRecoveryDetails.forPublicIdMismatch(
                expectedMismatchPub,
                actualMismatchWithinNsPub,
                true,
                MediaMismatchRecoveryDetails.STATUS_DESTROY_FAILED,
                "INITIAL_COMPENSATION_FAILED",
                Instant.now().minusSeconds(60)
        ).toJson();
        MediaAsset mismatchAsset = seedUploadPending(expectedMismatchPub, ownerId, Instant.now().minusSeconds(30), validMismatchJson);

        MediaAsset malformedAsset = seedUploadPending(
                malformedPub,
                ownerId,
                Instant.now().minusSeconds(30),
                "{\"failureType\":\"PUBLIC_ID_MISMATCH\",\"providerReportedPublicId\":\"" + untrustedSentinel
        );

        String outsideMismatchJson = MediaMismatchRecoveryDetails.forPublicIdMismatch(
                outsideNsExpectedPub,
                outsideNsActualPub,
                false,
                MediaMismatchRecoveryDetails.STATUS_SKIPPED_OUTSIDE_NAMESPACE,
                "OUTSIDE_NAMESPACE",
                Instant.now().minusSeconds(60)
        ).toJson();
        MediaAsset outsideAsset = seedUploadPending(outsideNsExpectedPub, ownerId, Instant.now().minusSeconds(30), outsideMismatchJson);

        MediaAsset existingAttached = seedUploadPending(existingAttachedPub, ownerId, Instant.now().plusSeconds(60), null);
        existingAttached.markStaged(
                "https://res.cloudinary.com/demo/image/upload/v1/" + existingAttachedPub + ".jpg",
                "jpg", 500, 500, 12000L, Instant.now().plusSeconds(3600)
        );
        existingAttached.markAttached(Instant.now());
        mediaAssetRepository.saveAndFlush(existingAttached);

        String collisionMismatchJson = MediaMismatchRecoveryDetails.forPublicIdMismatch(
                collisionExpectedPub,
                existingAttachedPub,
                true,
                MediaMismatchRecoveryDetails.STATUS_SKIPPED_COLLIDES_WITH_EXISTING_ASSET,
                "COLLISION",
                Instant.now().minusSeconds(60)
        ).toJson();
        MediaAsset collisionAsset = seedUploadPending(collisionExpectedPub, ownerId, Instant.now().minusSeconds(30), collisionMismatchJson);

        ListAppender<ILoggingEvent> implAppender = attachAppender(MediaAssetLifecycleServiceImpl.class);
        AtomicBoolean txActiveDuringDestroy = new AtomicBoolean(false);
        try {
            doAnswer(inv -> {
                if (TransactionSynchronizationManager.isActualTransactionActive()) {
                    txActiveDuringDestroy.set(true);
                }
                String pub = inv.getArgument(0);
                if (ambiguousPub.equals(pub)) {
                    return new MediaDeleteResult(pub, false, true, "not found");
                }
                return new MediaDeleteResult(pub, true, false, "ok");
            }).when(mediaStorageProvider).destroyImage(anyString());

            // Disabled cleanup short-circuits cleanly
            mediaProperties.getCleanup().setEnabled(false);
            MediaCleanupCycleResult disabledResult = lifecycleService.runCleanupCycle();
            assertThat(disabledResult.enabled()).isFalse();
            verify(mediaStorageProvider, never()).destroyImage(anyString());

            // Run enabled reconciliation cycle
            mediaProperties.getCleanup().setEnabled(true);
            MediaCleanupCycleResult result = lifecycleService.runCleanupCycle();
            assertThat(result.enabled()).isTrue();
            assertThat(result.uploadPendingLockAcquired()).isTrue();
            assertThat(result.uploadPendingProcessed()).isEqualTo(6);
            assertThat(txActiveDuringDestroy).isFalse();

            // 1. Plain expired UPLOAD_PENDING -> DELETED
            assertThat(reload(expiredAsset.getId()).getStatus()).isEqualTo(MediaAssetStatus.DELETED);

            // 2. Ambiguous first "not found" -> stays UPLOAD_PENDING waiting grace retry
            MediaAsset ambiguousAfterFirst = reload(ambiguousAsset.getId());
            assertThat(ambiguousAfterFirst.getStatus()).isEqualTo(MediaAssetStatus.UPLOAD_PENDING);
            assertThat(ambiguousAfterFirst.getDeleteAttempts()).isEqualTo(1);
            assertThat(ambiguousAfterFirst.getNextDeleteAttemptAt()).isAfter(Instant.now());

            // 3. Mismatch within namespace -> actual destroyed + expected checked -> DELETED + DESTROY_SUCCEEDED JSON
            verify(mediaStorageProvider, times(1)).destroyImage(actualMismatchWithinNsPub);
            verify(mediaStorageProvider, times(1)).destroyImage(expectedMismatchPub);
            MediaAsset mismatchAfter = reload(mismatchAsset.getId());
            assertThat(mismatchAfter.getStatus()).isEqualTo(MediaAssetStatus.DELETED);
            assertThat(MediaMismatchRecoveryDetails.tryParse(mismatchAfter.getLastError()))
                    .hasValueSatisfying(d -> assertThat(d.compensationStatus())
                            .isEqualTo(MediaMismatchRecoveryDetails.STATUS_DESTROY_SUCCEEDED));

            // 4. Malformed JSON -> conservative expected destroy -> DELETED; raw malformed string never logged!
            verify(mediaStorageProvider, times(1)).destroyImage(malformedPub);
            assertThat(reload(malformedAsset.getId()).getStatus()).isEqualTo(MediaAssetStatus.DELETED);
            assertThat(implAppender.list)
                    .extracting(ILoggingEvent::getFormattedMessage)
                    .noneMatch(msg -> msg.contains(untrustedSentinel));

            // 5. Out-of-namespace & colliding actualPublicId -> NEVER destroyed, escalated to DELETE_FAILED preserving IDs
            verify(mediaStorageProvider, never()).destroyImage(outsideNsActualPub);
            verify(mediaStorageProvider, never()).destroyImage(existingAttachedPub);
            MediaAsset outsideAfter = reload(outsideAsset.getId());
            assertThat(outsideAfter.getStatus()).isEqualTo(MediaAssetStatus.DELETE_FAILED);
            assertThat(outsideAfter.getNextDeleteAttemptAt()).isNull();
            assertThat(MediaMismatchRecoveryDetails.tryParse(outsideAfter.getLastError()))
                    .hasValueSatisfying(d -> {
                        assertThat(d.providerReportedPublicId()).isEqualTo(outsideNsActualPub);
                        assertThat(d.compensationStatus())
                                .isEqualTo(MediaMismatchRecoveryDetails.STATUS_DELETE_FAILED_MANUAL_INTERVENTION);
                        assertThat(d.detailCode()).isEqualTo(MediaMismatchRecoveryDetails.STATUS_SKIPPED_OUTSIDE_NAMESPACE);
                    });

            MediaAsset collisionAfter = reload(collisionAsset.getId());
            assertThat(collisionAfter.getStatus()).isEqualTo(MediaAssetStatus.DELETE_FAILED);
            assertThat(MediaMismatchRecoveryDetails.tryParse(collisionAfter.getLastError()))
                    .hasValueSatisfying(d -> assertThat(d.detailCode())
                            .isEqualTo(MediaMismatchRecoveryDetails.STATUS_SKIPPED_COLLIDES_WITH_EXISTING_ASSET));

            // 6. Second cycle after ambiguous grace expires confirms non-creation -> DELETED
            transactionTemplate.executeWithoutResult(status -> jdbcTemplate.update(
                    "UPDATE media_assets SET upload_lease_expires_at = ?, next_delete_attempt_at = ? WHERE id = ?",
                    java.sql.Timestamp.from(Instant.now().minusSeconds(5)),
                    java.sql.Timestamp.from(Instant.now().minusSeconds(5)),
                    ambiguousAsset.getId()
            ));
            lifecycleService.runCleanupCycle();
            assertThat(reload(ambiguousAsset.getId()).getStatus()).isEqualTo(MediaAssetStatus.DELETED);
        } finally {
            detachAppender(MediaAssetLifecycleServiceImpl.class, implAppender);
        }
    }

    @Test
    void shouldHandleStagedExpiryDelayDeletePendingRetriesSecretScrubbingAndDeleteFailedPreservation() {
        UUID ownerId = createUser("wp07d.sched.del@cookly.vn");
        mediaProperties.getCloudinary().setApiSecret("SuperSecretCloudinaryToken987");
        mediaProperties.getCloudinary().setApiKey("SecretApiKey654");

        String stagedDelayedPub = "cookly/test/recipes/2026/12/staged-delay";
        String stagedNotFoundPub = "cookly/test/recipes/2026/12/staged-nf";
        String failForeverPub = "cookly/test/recipes/2026/12/del-fail-forever";

        MediaAsset stagedDelayed = seedStaged(stagedDelayedPub, ownerId, Instant.now().minusSeconds(20));
        MediaAsset stagedNotFound = seedStaged(stagedNotFoundPub, ownerId, Instant.now().minusSeconds(20));
        MediaAsset failForever = seedDeletePending(failForeverPub, ownerId, Instant.now().minusSeconds(5));

        AtomicBoolean txActiveDuringDestroy = new AtomicBoolean(false);
        doAnswer(inv -> {
            if (TransactionSynchronizationManager.isActualTransactionActive()) {
                txActiveDuringDestroy.set(true);
            }
            String pub = inv.getArgument(0);
            if (stagedNotFoundPub.equals(pub)) {
                return new MediaDeleteResult(pub, false, true, "not found");
            }
            if (failForeverPub.equals(pub)) {
                throw new MediaStorageException(
                        MediaStorageErrorKind.UPSTREAM_SERVER_ERROR,
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "MEDIA_STORAGE_UNAVAILABLE",
                        "503 error api_secret=SuperSecretCloudinaryToken987 signature=abc123 "
                                + "cloudinary://SecretApiKey654:SuperSecretCloudinaryToken987@demo"
                );
            }
            return new MediaDeleteResult(pub, true, false, "ok");
        }).when(mediaStorageProvider).destroyImage(anyString());

        // With stagedCleanupDelaySeconds = 120: transitions STAGED -> DELETE_PENDING WITHOUT immediate Cloudinary destroy
        mediaProperties.getCleanup().setStagedCleanupDelaySeconds(120);
        MediaCleanupCycleResult firstCycle = lifecycleService.runCleanupCycle();
        assertThat(firstCycle.stagedTransitioned()).isEqualTo(2);
        assertThat(firstCycle.stagedImmediateDeleted()).isZero();
        assertThat(txActiveDuringDestroy).isFalse();

        MediaAsset delayedAfterTransition = reload(stagedDelayed.getId());
        assertThat(delayedAfterTransition.getStatus()).isEqualTo(MediaAssetStatus.DELETE_PENDING);
        assertThat(delayedAfterTransition.getNextDeleteAttemptAt()).isAfter(Instant.now().plusSeconds(60));
        verify(mediaStorageProvider, never()).destroyImage(stagedDelayedPub);
        verify(mediaStorageProvider, never()).destroyImage(stagedNotFoundPub);

        // failForever attempt 1 -> stays DELETE_PENDING, secret scrubbed, exponential backoff applied
        MediaAsset failAttempt1 = reload(failForever.getId());
        assertThat(failAttempt1.getStatus()).isEqualTo(MediaAssetStatus.DELETE_PENDING);
        assertThat(failAttempt1.getDeleteAttempts()).isEqualTo(1);
        assertThat(failAttempt1.getLastError()).doesNotContain("SuperSecretCloudinaryToken987");
        assertThat(failAttempt1.getLastError()).doesNotContain("SecretApiKey654");
        assertThat(failAttempt1.getLastError()).doesNotContain("signature=abc123");
        assertThat(failAttempt1.getLastError()).contains("[REDACTED]");
        assertThat(failAttempt1.getNextDeleteAttemptAt()).isAfter(Instant.now());

        // Age delayed staged assets + failForever past due -> attempt 2 destroys stagedDelayed/stagedNotFound ("not found" -> DELETED!)
        ageNextDeleteAttempt(stagedDelayed.getId(), stagedNotFound.getId(), failForever.getId());
        lifecycleService.runCleanupCycle();
        assertThat(reload(stagedDelayed.getId()).getStatus()).isEqualTo(MediaAssetStatus.DELETED);
        assertThat(reload(stagedNotFound.getId()).getStatus()).isEqualTo(MediaAssetStatus.DELETED);
        assertThat(reload(failForever.getId()).getStatus()).isEqualTo(MediaAssetStatus.DELETE_PENDING);
        assertThat(reload(failForever.getId()).getDeleteAttempts()).isEqualTo(2);

        // Attempt 3 hits maxDeleteAttempts=3 -> DELETE_FAILED preserved in PostgreSQL
        ageNextDeleteAttempt(failForever.getId());
        MediaCleanupCycleResult terminalCycle = lifecycleService.runCleanupCycle();
        assertThat(terminalCycle.deletePendingFailed()).isEqualTo(1);

        MediaAsset failTerminal = reload(failForever.getId());
        assertThat(failTerminal.getStatus()).isEqualTo(MediaAssetStatus.DELETE_FAILED);
        assertThat(failTerminal.getDeleteAttempts()).isEqualTo(3);
        assertThat(failTerminal.getNextDeleteAttemptAt()).isNull();
        assertThat(failTerminal.getLastError()).doesNotContain("SuperSecretCloudinaryToken987");
        assertThat(failTerminal.getLastError()).doesNotContain("SecretApiKey654");
    }

    @Test
    void shouldRespectAdvisoryLockContentionSkipLockedLeaseRecoveryAndBatchBound() throws Exception {
        UUID ownerId = createUser("wp07d.sched.lock@cookly.vn");
        mediaProperties.getCleanup().setBatchSize(2);
        doAnswer(inv -> new MediaDeleteResult(inv.getArgument(0), true, false, "ok"))
                .when(mediaStorageProvider).destroyImage(anyString());

        MediaAsset d1 = seedDeletePending("cookly/test/recipes/2026/12/lock-d1", ownerId, Instant.now().minusSeconds(40));
        MediaAsset d2 = seedDeletePending("cookly/test/recipes/2026/12/lock-d2", ownerId, Instant.now().minusSeconds(30));
        MediaAsset d3 = seedDeletePending("cookly/test/recipes/2026/12/lock-d3", ownerId, Instant.now().minusSeconds(20));
        MediaAsset d4FutureLease = seedDeletePending("cookly/test/recipes/2026/12/lock-d4-lease", ownerId, Instant.now().plusSeconds(300));
        MediaAsset s1 = seedStaged("cookly/test/recipes/2026/12/lock-s1", ownerId, Instant.now().minusSeconds(20));

        long deletePendingAdvisoryKey = mediaProperties.getCleanup().getLockKey() + 2L;
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            // 1. Advisory lock contention on DELETE_PENDING (offset +2): skips DELETE_PENDING while STAGED (offset +1) still runs
            CountDownLatch advisoryHeld = new CountDownLatch(1);
            CountDownLatch releaseAdvisory = new CountDownLatch(1);
            Future<?> advisoryHolder = executor.submit(() -> transactionTemplate.executeWithoutResult(status -> {
                Boolean locked = jdbcTemplate.queryForObject(
                        "SELECT pg_try_advisory_xact_lock(?)",
                        Boolean.class,
                        deletePendingAdvisoryKey
                );
                assertThat(locked).isTrue();
                advisoryHeld.countDown();
                try {
                    assertThat(releaseAdvisory.await(15, TimeUnit.SECONDS)).isTrue();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));

            assertThat(advisoryHeld.await(10, TimeUnit.SECONDS)).isTrue();
            MediaCleanupCycleResult contended = lifecycleService.runCleanupCycle();
            assertThat(contended.deletePendingLockAcquired()).isFalse();
            assertThat(contended.deletePendingProcessed()).isZero();
            assertThat(contended.stagedLockAcquired()).isTrue();
            assertThat(contended.stagedImmediateDeleted()).isEqualTo(1);
            assertThat(reload(s1.getId()).getStatus()).isEqualTo(MediaAssetStatus.DELETED);
            assertThat(reload(d1.getId()).getStatus()).isEqualTo(MediaAssetStatus.DELETE_PENDING);
            releaseAdvisory.countDown();
            advisoryHolder.get(15, TimeUnit.SECONDS);

            // 2. FOR UPDATE SKIP LOCKED on d1 + batchSize=2: skips locked d1, cleans due d2 & d3, respects future lease on d4
            CountDownLatch rowLocked = new CountDownLatch(1);
            CountDownLatch releaseRowLock = new CountDownLatch(1);
            Future<?> rowLocker = executor.submit(() -> transactionTemplate.executeWithoutResult(status -> {
                mediaAssetRepository.findByIdForUpdate(d1.getId()).orElseThrow();
                rowLocked.countDown();
                try {
                    assertThat(releaseRowLock.await(15, TimeUnit.SECONDS)).isTrue();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }));

            assertThat(rowLocked.await(10, TimeUnit.SECONDS)).isTrue();
            MediaCleanupCycleResult skipLockedResult = lifecycleService.runCleanupCycle();
            assertThat(skipLockedResult.deletePendingLockAcquired()).isTrue();
            assertThat(skipLockedResult.deletePendingDeleted()).isEqualTo(2);
            assertThat(reload(d1.getId()).getStatus()).isEqualTo(MediaAssetStatus.DELETE_PENDING);
            assertThat(reload(d2.getId()).getStatus()).isEqualTo(MediaAssetStatus.DELETED);
            assertThat(reload(d3.getId()).getStatus()).isEqualTo(MediaAssetStatus.DELETED);
            assertThat(reload(d4FutureLease.getId()).getStatus()).isEqualTo(MediaAssetStatus.DELETE_PENDING);
            releaseRowLock.countDown();
            rowLocker.get(15, TimeUnit.SECONDS);

            // 3. After lock released & lease expires: next cycle recovers remaining assets (d1 & aged d4)
            ageNextDeleteAttempt(d4FutureLease.getId());
            lifecycleService.runCleanupCycle();
            assertThat(reload(d1.getId()).getStatus()).isEqualTo(MediaAssetStatus.DELETED);
            assertThat(reload(d4FutureLease.getId()).getStatus()).isEqualTo(MediaAssetStatus.DELETED);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void shouldSuppressRepeatedSchedulerFailureLogsDuringCooldownAndLogRecovery() {
        MediaAssetLifecycleService mockLifecycle = mock(MediaAssetLifecycleService.class);
        AtomicReference<Instant> clockNow = new AtomicReference<>(Instant.parse("2026-12-25T10:00:00Z"));
        Clock mutableClock = new Clock() {
            @Override
            public java.time.ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return clockNow.get();
            }
        };

        MediaProperties props = new MediaProperties();
        props.getCleanup().setFailureLogCooldownSeconds(60);
        MediaCleanupScheduler scheduler = new MediaCleanupScheduler(mockLifecycle, props, mutableClock);

        when(mockLifecycle.runCleanupCycle()).thenThrow(new RuntimeException("Simulated DB down"));
        ListAppender<ILoggingEvent> appender = attachAppender(MediaCleanupScheduler.class);
        try {
            // t=0 -> logged WARN #1
            scheduler.executeScheduledCleanup();
            // t=+10s & +20s -> within 60s cooldown, suppressed from WARN
            clockNow.set(Instant.parse("2026-12-25T10:00:10Z"));
            scheduler.executeScheduledCleanup();
            clockNow.set(Instant.parse("2026-12-25T10:00:20Z"));
            scheduler.executeScheduledCleanup();
            // t=+65s -> cooldown elapsed, logs WARN with suppressedFailures=2
            clockNow.set(Instant.parse("2026-12-25T10:01:05Z"));
            scheduler.executeScheduledCleanup();

            // Recovery at t=+70s -> logs INFO recovery after 4 consecutive failures
            org.mockito.Mockito.doReturn(MediaCleanupCycleResult.disabled())
                    .when(mockLifecycle)
                    .runCleanupCycle();
            clockNow.set(Instant.parse("2026-12-25T10:01:10Z"));
            scheduler.executeScheduledCleanup();

            List<ILoggingEvent> warnEvents = appender.list.stream()
                    .filter(e -> e.getLevel() == Level.WARN)
                    .toList();
            List<ILoggingEvent> infoEvents = appender.list.stream()
                    .filter(e -> e.getLevel() == Level.INFO)
                    .toList();

            assertThat(warnEvents).hasSize(2);
            assertThat(warnEvents.get(0).getFormattedMessage()).contains("consecutiveFailures=1");
            assertThat(warnEvents.get(1).getFormattedMessage())
                    .contains("consecutiveFailures=4")
                    .contains("suppressedFailures=2");
            assertThat(infoEvents).hasSize(1);
            assertThat(infoEvents.get(0).getFormattedMessage()).contains("recovered after 4 consecutive failure(s)");
        } finally {
            detachAppender(MediaCleanupScheduler.class, appender);
        }
    }

    private UUID createUser(String email) {
        UserResponse user = userService.createUser(new CreateUserRequest(email, null, "StrongPass!2026", "Sched User"));
        createdUserIds.add(user.id());
        return user.id();
    }

    private MediaAsset seedUploadPending(String publicId, UUID ownerId, Instant leaseExpiresAt, String lastError) {
        MediaAsset asset = MediaAsset.createUploadPending(publicId, MediaAssetScope.RECIPE_IMAGE, ownerId, leaseExpiresAt);
        if (lastError != null) {
            asset.recordMismatchRecoveryPending(lastError);
        }
        MediaAsset saved = mediaAssetRepository.saveAndFlush(asset);
        createdMediaIds.add(saved.getId());
        return saved;
    }

    private MediaAsset seedStaged(String publicId, UUID ownerId, Instant stagedExpiresAt) {
        MediaAsset asset = MediaAsset.createUploadPending(
                publicId, MediaAssetScope.RECIPE_IMAGE, ownerId, Instant.now().plusSeconds(60)
        );
        asset.markStaged(
                "https://res.cloudinary.com/demo/image/upload/v1/" + publicId + ".jpg",
                "jpg", 640, 480, 20000L, stagedExpiresAt
        );
        MediaAsset saved = mediaAssetRepository.saveAndFlush(asset);
        createdMediaIds.add(saved.getId());
        return saved;
    }

    private MediaAsset seedDeletePending(String publicId, UUID ownerId, Instant nextAttemptAt) {
        MediaAsset asset = MediaAsset.createUploadPending(
                publicId, MediaAssetScope.RECIPE_IMAGE, ownerId, Instant.now().plusSeconds(60)
        );
        asset.markStaged(
                "https://res.cloudinary.com/demo/image/upload/v1/" + publicId + ".jpg",
                "jpg", 640, 480, 20000L, Instant.now().plusSeconds(3600)
        );
        asset.markAttached(Instant.now().minusSeconds(60));
        asset.markDeletePendingFromAttachedRelease(nextAttemptAt);
        MediaAsset saved = mediaAssetRepository.saveAndFlush(asset);
        createdMediaIds.add(saved.getId());
        return saved;
    }

    private void ageNextDeleteAttempt(UUID... assetIds) {
        java.sql.Timestamp past = java.sql.Timestamp.from(Instant.now().minusSeconds(10));
        transactionTemplate.executeWithoutResult(status -> {
            for (UUID assetId : assetIds) {
                jdbcTemplate.update("UPDATE media_assets SET next_delete_attempt_at = ? WHERE id = ?", past, assetId);
            }
        });
    }

    private MediaAsset reload(UUID assetId) {
        return mediaAssetRepository.findById(assetId).orElseThrow();
    }

    private static ListAppender<ILoggingEvent> attachAppender(Class<?> targetClass) {
        Logger logger = (Logger) LoggerFactory.getLogger(targetClass);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        return appender;
    }

    private static void detachAppender(Class<?> targetClass, ListAppender<ILoggingEvent> appender) {
        Logger logger = (Logger) LoggerFactory.getLogger(targetClass);
        logger.detachAppender(appender);
        appender.stop();
    }
}
