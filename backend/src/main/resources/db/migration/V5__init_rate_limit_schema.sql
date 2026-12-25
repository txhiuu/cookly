-- =============================================================================
-- V5: PostgreSQL Distributed Rate Limit Schema (Token Bucket Foundation)
-- Cookly - Batch 02 / WP04-E2.2
-- =============================================================================

CREATE TABLE rate_limit_buckets (
    bucket_key VARCHAR(192) PRIMARY KEY,
    policy_name VARCHAR(64) NOT NULL,
    policy_version INTEGER NOT NULL DEFAULT 1,
    capacity NUMERIC(18, 6) NOT NULL,
    refill_rate_per_second NUMERIC(18, 6) NOT NULL,
    tokens NUMERIC(18, 6) NOT NULL,
    last_refilled_at TIMESTAMPTZ NOT NULL,
    blocked_until TIMESTAMPTZ,
    expires_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ck_rate_limit_buckets_key_not_blank CHECK (LENGTH(TRIM(bucket_key)) > 0),
    CONSTRAINT ck_rate_limit_buckets_policy_not_blank CHECK (LENGTH(TRIM(policy_name)) > 0),
    CONSTRAINT ck_rate_limit_buckets_policy_version CHECK (policy_version >= 1),
    CONSTRAINT ck_rate_limit_buckets_capacity_positive CHECK (capacity > 0),
    CONSTRAINT ck_rate_limit_buckets_refill_positive CHECK (refill_rate_per_second > 0),
    CONSTRAINT ck_rate_limit_buckets_tokens_non_negative CHECK (tokens >= 0),
    CONSTRAINT ck_rate_limit_buckets_tokens_within_capacity CHECK (tokens <= capacity),
    CONSTRAINT ck_rate_limit_buckets_expires_after_created CHECK (expires_at >= created_at)
);

CREATE INDEX idx_rate_limit_buckets_expires_at
    ON rate_limit_buckets (expires_at);

CREATE INDEX idx_rate_limit_buckets_policy_expires
    ON rate_limit_buckets (policy_name, expires_at);
