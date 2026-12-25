package com.cookly.media.service;

import com.cookly.media.config.MediaProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.Objects;

/**
 * Best-effort low-latency post-commit wakeup for newly released {@code DELETE_PENDING} media assets.
 * Durable cleanup remains guaranteed in PostgreSQL via {@code DELETE_PENDING} rows and {@link MediaCleanupScheduler}.
 */
@Component
public class MediaAssetCleanupEventListener {

    private static final Logger log = LoggerFactory.getLogger(MediaAssetCleanupEventListener.class);

    private final MediaAssetLifecycleService lifecycleService;
    private final MediaProperties mediaProperties;

    public MediaAssetCleanupEventListener(
            MediaAssetLifecycleService lifecycleService,
            MediaProperties mediaProperties
    ) {
        this.lifecycleService = Objects.requireNonNull(lifecycleService, "lifecycleService must not be null");
        this.mediaProperties = Objects.requireNonNull(mediaProperties, "mediaProperties must not be null");
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onCleanupRequested(MediaAssetCleanupRequestedEvent event) {
        if (event == null || event.assetIds() == null || event.assetIds().isEmpty()) {
            return;
        }
        if (!mediaProperties.getCleanup().isTriggerAfterCommit()) {
            return;
        }
        try {
            lifecycleService.processSpecificDeletePendingAssets(event.assetIds());
        } catch (RuntimeException ex) {
            log.warn(
                    "Best-effort AFTER_COMMIT media cleanup failed (durable DELETE_PENDING remains scheduled): {}",
                    ex.getMessage()
            );
        }
    }
}
