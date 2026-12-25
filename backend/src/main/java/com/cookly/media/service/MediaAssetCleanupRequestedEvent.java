package com.cookly.media.service;

import java.util.List;
import java.util.UUID;

/**
 * Low-latency application event emitted inside a committing write transaction after unreferenced
 * assets transition to {@code DELETE_PENDING}. Serves strictly as a post-commit wakeup hint;
 * durable cleanup remains guaranteed by {@code DELETE_PENDING} rows and {@code MediaCleanupScheduler}.
 */
public record MediaAssetCleanupRequestedEvent(List<UUID> assetIds) {
}
