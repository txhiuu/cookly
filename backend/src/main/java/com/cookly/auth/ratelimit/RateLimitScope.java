package com.cookly.auth.ratelimit;

/**
 * Identity dimensions used to namespace pseudonymous HMAC rate-limit bucket keys.
 */
public enum RateLimitScope {
    IP,
    EMAIL,
    IP_EMAIL,
    USER,
    TOKEN_FAMILY
}
