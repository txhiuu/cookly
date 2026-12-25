package com.cookly.auth.ratelimit;

import java.util.List;

/**
 * Persistence engine for atomic Token Bucket consumption against distributed shared state.
 */
public interface RateLimitStore {

    RateLimitDecision consume(String storageBucketKey, RateLimitPolicy policy);

    default RateLimitDecision consumeAll(List<RateLimitBucketRequest> requests) {
        if (requests == null || requests.isEmpty()) {
            throw new IllegalArgumentException("requests must not be empty");
        }
        if (requests.size() == 1) {
            RateLimitBucketRequest single = requests.get(0);
            return consume(single.storageBucketKey(), single.policy());
        }
        throw new UnsupportedOperationException("Multi-bucket atomic consume must be implemented by store");
    }

    default RateLimitCleanupBatchResult cleanupExpiredBatch(
            int batchSize,
            long advisoryLockKey,
            long lockTimeoutMs
    ) {
        throw new UnsupportedOperationException("Batch cleanup must be implemented by store");
    }
}
