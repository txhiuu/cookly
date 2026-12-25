package com.cookly.auth.ratelimit;

import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * PostgreSQL 18 atomic Token Bucket store backed by single-statement
 * {@code INSERT ... ON CONFLICT (bucket_key) DO UPDATE ... RETURNING OLD.*, NEW.*}.
 * Runs inside an isolated short {@code REQUIRES_NEW} transaction so auth rollbacks cannot refund tokens
 * and PostgreSQL {@code statement_timestamp()} provides a single consistent clock across all instances.
 */
@Repository
public class PostgresRateLimitStore implements RateLimitStore {

    private static final BigDecimal THOUSAND = BigDecimal.valueOf(1000L);

    private static final String ATOMIC_CONSUME_SQL = """
            WITH params AS (
                SELECT
                    statement_timestamp() AS now_ts,
                    CAST(:bucketKey AS VARCHAR(192)) AS bucket_key,
                    CAST(:policyName AS VARCHAR(64)) AS policy_name,
                    CAST(:policyVersion AS INTEGER) AS policy_version,
                    CAST(:capacity AS NUMERIC(18, 6)) AS capacity,
                    CAST(:refillRatePerSecond AS NUMERIC(18, 6)) AS refill_rate_per_second,
                    CAST(:cost AS NUMERIC(18, 6)) AS cost,
                    CAST(:ttlSeconds AS BIGINT) AS ttl_seconds,
                    CAST(:cooldownSeconds AS NUMERIC(18, 3)) AS cooldown_seconds
            )
            INSERT INTO rate_limit_buckets (
                bucket_key,
                policy_name,
                policy_version,
                capacity,
                refill_rate_per_second,
                tokens,
                last_refilled_at,
                blocked_until,
                expires_at,
                created_at,
                updated_at
            )
            SELECT
                p.bucket_key,
                p.policy_name,
                p.policy_version,
                p.capacity,
                p.refill_rate_per_second,
                GREATEST(0::NUMERIC(18, 6), p.capacity - p.cost),
                p.now_ts,
                NULL,
                p.now_ts + (p.ttl_seconds * INTERVAL '1 second'),
                p.now_ts,
                p.now_ts
            FROM params p
            ON CONFLICT (bucket_key) DO UPDATE SET
                policy_name = EXCLUDED.policy_name,
                policy_version = EXCLUDED.policy_version,
                capacity = EXCLUDED.capacity,
                refill_rate_per_second = EXCLUDED.refill_rate_per_second,
                tokens = CASE
                    WHEN (rate_limit_buckets.expires_at <= EXCLUDED.updated_at)
                      OR (rate_limit_buckets.policy_name <> EXCLUDED.policy_name)
                      OR (rate_limit_buckets.policy_version <> EXCLUDED.policy_version)
                      OR (rate_limit_buckets.capacity <> EXCLUDED.capacity)
                      OR (rate_limit_buckets.refill_rate_per_second <> EXCLUDED.refill_rate_per_second)
                    THEN EXCLUDED.tokens
                    WHEN (rate_limit_buckets.blocked_until IS NULL OR rate_limit_buckets.blocked_until <= EXCLUDED.updated_at)
                     AND LEAST(
                            EXCLUDED.capacity,
                            rate_limit_buckets.tokens + (
                                GREATEST(0::NUMERIC, EXTRACT(EPOCH FROM (EXCLUDED.updated_at - rate_limit_buckets.last_refilled_at))::NUMERIC)
                                * EXCLUDED.refill_rate_per_second
                            )
                         ) >= :cost
                    THEN GREATEST(
                            0::NUMERIC(18, 6),
                            LEAST(
                                EXCLUDED.capacity,
                                rate_limit_buckets.tokens + (
                                    GREATEST(0::NUMERIC, EXTRACT(EPOCH FROM (EXCLUDED.updated_at - rate_limit_buckets.last_refilled_at))::NUMERIC)
                                    * EXCLUDED.refill_rate_per_second
                                )
                            ) - :cost
                         )
                    ELSE rate_limit_buckets.tokens
                END,
                last_refilled_at = CASE
                    WHEN (rate_limit_buckets.expires_at <= EXCLUDED.updated_at)
                      OR (rate_limit_buckets.policy_name <> EXCLUDED.policy_name)
                      OR (rate_limit_buckets.policy_version <> EXCLUDED.policy_version)
                      OR (rate_limit_buckets.capacity <> EXCLUDED.capacity)
                      OR (rate_limit_buckets.refill_rate_per_second <> EXCLUDED.refill_rate_per_second)
                      OR (
                            (rate_limit_buckets.blocked_until IS NULL OR rate_limit_buckets.blocked_until <= EXCLUDED.updated_at)
                        AND LEAST(
                                EXCLUDED.capacity,
                                rate_limit_buckets.tokens + (
                                    GREATEST(0::NUMERIC, EXTRACT(EPOCH FROM (EXCLUDED.updated_at - rate_limit_buckets.last_refilled_at))::NUMERIC)
                                    * EXCLUDED.refill_rate_per_second
                                )
                            ) >= :cost
                      )
                    THEN EXCLUDED.updated_at
                    ELSE rate_limit_buckets.last_refilled_at
                END,
                blocked_until = CASE
                    WHEN (rate_limit_buckets.expires_at <= EXCLUDED.updated_at)
                      OR (rate_limit_buckets.policy_name <> EXCLUDED.policy_name)
                      OR (rate_limit_buckets.policy_version <> EXCLUDED.policy_version)
                      OR (rate_limit_buckets.capacity <> EXCLUDED.capacity)
                      OR (rate_limit_buckets.refill_rate_per_second <> EXCLUDED.refill_rate_per_second)
                    THEN NULL
                    WHEN (rate_limit_buckets.blocked_until IS NULL OR rate_limit_buckets.blocked_until <= EXCLUDED.updated_at)
                     AND LEAST(
                            EXCLUDED.capacity,
                            rate_limit_buckets.tokens + (
                                GREATEST(0::NUMERIC, EXTRACT(EPOCH FROM (EXCLUDED.updated_at - rate_limit_buckets.last_refilled_at))::NUMERIC)
                                * EXCLUDED.refill_rate_per_second
                            )
                         ) >= :cost
                    THEN NULL
                    WHEN rate_limit_buckets.blocked_until IS NOT NULL
                     AND rate_limit_buckets.blocked_until > EXCLUDED.updated_at
                    THEN rate_limit_buckets.blocked_until
                    WHEN :cooldownSeconds > 0
                    THEN EXCLUDED.updated_at + (:cooldownSeconds * INTERVAL '1 second')
                    ELSE NULL
                END,
                expires_at = CASE
                    WHEN (rate_limit_buckets.expires_at <= EXCLUDED.updated_at)
                      OR (rate_limit_buckets.policy_name <> EXCLUDED.policy_name)
                      OR (rate_limit_buckets.policy_version <> EXCLUDED.policy_version)
                      OR (rate_limit_buckets.capacity <> EXCLUDED.capacity)
                      OR (rate_limit_buckets.refill_rate_per_second <> EXCLUDED.refill_rate_per_second)
                      OR (
                            (rate_limit_buckets.blocked_until IS NULL OR rate_limit_buckets.blocked_until <= EXCLUDED.updated_at)
                        AND LEAST(
                                EXCLUDED.capacity,
                                rate_limit_buckets.tokens + (
                                    GREATEST(0::NUMERIC, EXTRACT(EPOCH FROM (EXCLUDED.updated_at - rate_limit_buckets.last_refilled_at))::NUMERIC)
                                    * EXCLUDED.refill_rate_per_second
                                )
                            ) >= :cost
                      )
                    THEN EXCLUDED.expires_at
                    WHEN (rate_limit_buckets.blocked_until IS NULL OR rate_limit_buckets.blocked_until <= EXCLUDED.updated_at)
                     AND :cooldownSeconds > 0
                    THEN GREATEST(
                            rate_limit_buckets.expires_at,
                            EXCLUDED.updated_at + (:cooldownSeconds * INTERVAL '1 second')
                         )
                    ELSE rate_limit_buckets.expires_at
                END,
                updated_at = EXCLUDED.updated_at
            RETURNING
                (
                    OLD.bucket_key IS NULL
                    OR OLD.expires_at <= NEW.updated_at
                    OR OLD.policy_name <> NEW.policy_name
                    OR OLD.policy_version <> NEW.policy_version
                    OR OLD.capacity <> NEW.capacity
                    OR OLD.refill_rate_per_second <> NEW.refill_rate_per_second
                    OR (
                        (OLD.blocked_until IS NULL OR OLD.blocked_until <= NEW.updated_at)
                        AND LEAST(
                                NEW.capacity,
                                OLD.tokens + (
                                    GREATEST(0::NUMERIC, EXTRACT(EPOCH FROM (NEW.updated_at - OLD.last_refilled_at))::NUMERIC)
                                    * NEW.refill_rate_per_second
                                )
                            ) >= :cost
                    )
                ) AS decision_allowed,
                CASE
                    WHEN OLD.bucket_key IS NULL
                      OR OLD.expires_at <= NEW.updated_at
                      OR OLD.policy_name <> NEW.policy_name
                      OR OLD.policy_version <> NEW.policy_version
                      OR OLD.capacity <> NEW.capacity
                      OR OLD.refill_rate_per_second <> NEW.refill_rate_per_second
                    THEN NEW.tokens
                    ELSE LEAST(
                            NEW.capacity,
                            OLD.tokens + (
                                GREATEST(0::NUMERIC, EXTRACT(EPOCH FROM (NEW.updated_at - OLD.last_refilled_at))::NUMERIC)
                                * NEW.refill_rate_per_second
                            )
                         )
                END AS available_before,
                NEW.policy_name AS new_policy_name,
                NEW.tokens AS new_tokens,
                NEW.blocked_until AS new_blocked_until,
                NEW.expires_at AS new_expires_at,
                NEW.updated_at AS evaluated_at
            """;

    private static final String PERSIST_COOLDOWN_SQL = """
            UPDATE rate_limit_buckets
            SET blocked_until = statement_timestamp() + (:cooldownSeconds * INTERVAL '1 second'),
                expires_at = GREATEST(
                    expires_at,
                    statement_timestamp() + (:cooldownSeconds * INTERVAL '1 second')
                ),
                updated_at = statement_timestamp()
            WHERE bucket_key = :bucketKey
              AND (blocked_until IS NULL OR blocked_until <= statement_timestamp())
            """;

    private static final String CLEANUP_EXPIRED_BATCH_SQL = """
            WITH expired_batch AS (
                SELECT ctid
                FROM rate_limit_buckets
                WHERE expires_at <= statement_timestamp()
                  AND (blocked_until IS NULL OR blocked_until <= statement_timestamp())
                ORDER BY expires_at ASC
                LIMIT :batchSize
                FOR UPDATE SKIP LOCKED
            )
            DELETE FROM rate_limit_buckets target
            USING expired_batch batch
            WHERE target.ctid = batch.ctid
            """;

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final TransactionTemplate requiresNewTransactionTemplate;

    public PostgresRateLimitStore(
            NamedParameterJdbcTemplate jdbcTemplate,
            PlatformTransactionManager transactionManager
    ) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate, "jdbcTemplate must not be null");
        Objects.requireNonNull(transactionManager, "transactionManager must not be null");
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.requiresNewTransactionTemplate = template;
    }

    @Override
    public RateLimitDecision consume(String storageBucketKey, RateLimitPolicy policy) {
        if (storageBucketKey == null || storageBucketKey.isBlank()) {
            throw new IllegalArgumentException("storageBucketKey must not be blank");
        }
        Objects.requireNonNull(policy, "policy must not be null");

        try {
            RateLimitDecision decision = requiresNewTransactionTemplate.execute(status ->
                    executeSingleUpsert(storageBucketKey, policy)
            );
            if (decision == null) {
                throw new RateLimitStoreException("Rate limit upsert did not return a decision row", null);
            }
            return decision;
        } catch (DataAccessException | TransactionException ex) {
            throw new RateLimitStoreException("Failed to execute PostgreSQL rate-limit bucket upsert", ex);
        }
    }

    @Override
    public RateLimitDecision consumeAll(List<RateLimitBucketRequest> requests) {
        if (requests == null || requests.isEmpty()) {
            throw new IllegalArgumentException("requests must not be empty");
        }
        if (requests.size() == 1) {
            RateLimitBucketRequest single = requests.get(0);
            return consume(single.storageBucketKey(), single.policy());
        }

        // Deduplicate by storageBucketKey and sort strictly ascending so concurrent requests acquire row locks in deterministic global order (deadlock-free).
        Map<String, RateLimitBucketRequest> uniqueByKey = new LinkedHashMap<>();
        for (RateLimitBucketRequest request : requests) {
            Objects.requireNonNull(request, "bucket request must not be null");
            uniqueByKey.putIfAbsent(request.storageBucketKey(), request);
        }
        List<RateLimitBucketRequest> sortedRequests = uniqueByKey.values().stream()
                .sorted(Comparator.comparing(RateLimitBucketRequest::storageBucketKey))
                .toList();

        List<RateLimitBucketRequest> deniedWithCooldown = new ArrayList<>();
        RateLimitDecision batchDecision;
        try {
            batchDecision = requiresNewTransactionTemplate.execute(status -> {
                List<RateLimitDecision> allowedDecisions = new ArrayList<>(sortedRequests.size());
                RateLimitDecision worstDenial = null;

                for (RateLimitBucketRequest req : sortedRequests) {
                    RateLimitDecision decision = executeSingleUpsert(req.storageBucketKey(), req.policy());
                    if (!decision.allowed()) {
                        if (worstDenial == null || decision.retryAfter().compareTo(worstDenial.retryAfter()) > 0) {
                            worstDenial = decision;
                        }
                        if (req.policy().cooldownMillis() > 0L) {
                            deniedWithCooldown.add(req);
                        }
                    } else {
                        allowedDecisions.add(decision);
                    }
                }

                if (worstDenial != null) {
                    // Roll back tentative token deductions on every other bucket so a rejected request wastes zero tokens elsewhere.
                    status.setRollbackOnly();
                    return worstDenial;
                }

                return selectTightestAllowedDecision(allowedDecisions);
            });
        } catch (DataAccessException | TransactionException ex) {
            throw new RateLimitStoreException("Failed to execute PostgreSQL multi-bucket rate-limit upsert", ex);
        }

        if (batchDecision == null) {
            throw new RateLimitStoreException("Multi-bucket rate limit upsert did not produce a decision", null);
        }

        if (!batchDecision.allowed() && !deniedWithCooldown.isEmpty()) {
            persistCooldownsOnly(deniedWithCooldown);
        }

        return batchDecision;
    }

    @Override
    public RateLimitCleanupBatchResult cleanupExpiredBatch(
            int batchSize,
            long advisoryLockKey,
            long lockTimeoutMs
    ) {
        if (batchSize < 1 || batchSize > 10_000) {
            throw new IllegalArgumentException("batchSize must be between 1 and 10000");
        }
        if (advisoryLockKey == 0L) {
            throw new IllegalArgumentException("advisoryLockKey must not be 0");
        }
        if (lockTimeoutMs < 100L || lockTimeoutMs > 60_000L) {
            throw new IllegalArgumentException("lockTimeoutMs must be between 100 and 60000");
        }

        try {
            RateLimitCleanupBatchResult result = requiresNewTransactionTemplate.execute(status -> {
                Boolean acquired = jdbcTemplate.queryForObject(
                        "SELECT pg_try_advisory_xact_lock(:lockKey)",
                        new MapSqlParameterSource("lockKey", advisoryLockKey),
                        Boolean.class
                );
                if (!Boolean.TRUE.equals(acquired)) {
                    return new RateLimitCleanupBatchResult(false, 0);
                }

                // Parameterized validation guarantees lockTimeoutMs is strictly positive integer [100..60000].
                jdbcTemplate.getJdbcTemplate().execute("SET LOCAL lock_timeout = '" + lockTimeoutMs + "ms'");
                int deleted = jdbcTemplate.update(
                        CLEANUP_EXPIRED_BATCH_SQL,
                        new MapSqlParameterSource("batchSize", batchSize)
                );
                return new RateLimitCleanupBatchResult(true, Math.max(0, deleted));
            });
            if (result == null) {
                throw new RateLimitStoreException("Rate limit batch cleanup returned null result", null);
            }
            return result;
        } catch (DataAccessException | TransactionException ex) {
            throw new RateLimitStoreException("Failed to execute PostgreSQL rate-limit expired batch cleanup", ex);
        }
    }

    /**
     * Persists finite cooldown windows on denied buckets strictly in ascending bucket_key order
     * without deducting any tokens after multi-bucket rollback (prevents partial consumption race).
     */
    private void persistCooldownsOnly(List<RateLimitBucketRequest> deniedWithCooldown) {
        try {
            requiresNewTransactionTemplate.executeWithoutResult(status -> {
                for (RateLimitBucketRequest deniedCooldownReq : deniedWithCooldown) {
                    BigDecimal cooldownSeconds = BigDecimal.valueOf(deniedCooldownReq.policy().cooldownMillis())
                            .divide(THOUSAND, 3, RoundingMode.UNNECESSARY);
                    jdbcTemplate.update(
                            PERSIST_COOLDOWN_SQL,
                            new MapSqlParameterSource()
                                    .addValue("bucketKey", deniedCooldownReq.storageBucketKey())
                                    .addValue("cooldownSeconds", cooldownSeconds)
                    );
                }
            });
        } catch (DataAccessException | TransactionException ex) {
            throw new RateLimitStoreException("Failed to persist cooldown window on denied rate-limit bucket", ex);
        }
    }

    private RateLimitDecision executeSingleUpsert(String storageBucketKey, RateLimitPolicy policy) {
        BigDecimal cooldownSeconds = BigDecimal.valueOf(policy.cooldownMillis())
                .divide(THOUSAND, 3, RoundingMode.UNNECESSARY);

        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("bucketKey", storageBucketKey)
                .addValue("policyName", policy.policyName())
                .addValue("policyVersion", policy.policyVersion())
                .addValue("capacity", policy.capacity())
                .addValue("refillRatePerSecond", policy.refillRatePerSecond())
                .addValue("cost", policy.cost())
                .addValue("ttlSeconds", policy.ttlSecondsRoundedUp())
                .addValue("cooldownSeconds", cooldownSeconds);

        RateLimitDecision decision = jdbcTemplate.queryForObject(
                ATOMIC_CONSUME_SQL,
                params,
                (rs, rowNum) -> mapDecision(rs, policy)
        );
        if (decision == null) {
            throw new RateLimitStoreException("Rate limit upsert did not return a decision row", null);
        }
        return decision;
    }

    private static RateLimitDecision selectTightestAllowedDecision(List<RateLimitDecision> allowedDecisions) {
        RateLimitDecision tightest = allowedDecisions.get(0);
        for (int i = 1; i < allowedDecisions.size(); i++) {
            RateLimitDecision candidate = allowedDecisions.get(i);
            if (candidate.remainingTokens().compareTo(tightest.remainingTokens()) < 0) {
                tightest = candidate;
            }
        }
        return tightest;
    }

    private static RateLimitDecision mapDecision(ResultSet rs, RateLimitPolicy policy) throws SQLException {
        boolean allowed = rs.getBoolean("decision_allowed");
        String policyName = rs.getString("new_policy_name");
        BigDecimal availableBefore = rs.getBigDecimal("available_before");
        BigDecimal newTokens = rs.getBigDecimal("new_tokens");
        Instant blockedUntil = toInstant(rs.getObject("new_blocked_until", OffsetDateTime.class));
        Instant expiresAt = toInstant(rs.getObject("new_expires_at", OffsetDateTime.class));
        Instant evaluatedAt = toInstant(rs.getObject("evaluated_at", OffsetDateTime.class));

        if (allowed) {
            return RateLimitDecision.allowed(policyName, newTokens, evaluatedAt, expiresAt);
        }

        Duration retryAfter = RateLimitDecision.calculateRetryAfter(availableBefore, policy, blockedUntil, evaluatedAt);

        return RateLimitDecision.denied(
                policyName,
                availableBefore,
                retryAfter,
                evaluatedAt,
                expiresAt
        );
    }

    private static Instant toInstant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }
}
