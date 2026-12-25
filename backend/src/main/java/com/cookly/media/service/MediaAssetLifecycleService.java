package com.cookly.media.service;

import java.util.Collection;
import java.util.UUID;

/**
 * Orchestrates durable outbox cleanup and reconciliation for {@code media_assets}.
 * Implementations must execute external storage calls strictly outside active database transactions.
 */
public interface MediaAssetLifecycleService {

    /**
     * Runs one bounded multi-instance-safe cleanup cycle over expired {@code UPLOAD_PENDING},
     * expired {@code STAGED}, and due {@code DELETE_PENDING} records.
     */
    MediaCleanupCycleResult runCleanupCycle();

    /**
     * Best-effort fast-path cleanup for specific {@code DELETE_PENDING} asset IDs triggered after commit.
     */
    void processSpecificDeletePendingAssets(Collection<UUID> assetIds);
}
