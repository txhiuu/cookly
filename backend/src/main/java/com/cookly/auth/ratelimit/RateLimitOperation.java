package com.cookly.auth.ratelimit;

/**
 * Canonical authentication operation classifications mapped to fail-closed / fail-open policy (ADR-024).
 */
public enum RateLimitOperation {
    LOGIN(RateLimitFailureMode.FAIL_CLOSED),
    REGISTER(RateLimitFailureMode.FAIL_CLOSED),
    REFRESH(RateLimitFailureMode.FAIL_CLOSED),
    PASSWORD_FORGOT(RateLimitFailureMode.FAIL_CLOSED),
    PASSWORD_RESET(RateLimitFailureMode.FAIL_CLOSED),
    PASSWORD_CHANGE(RateLimitFailureMode.FAIL_CLOSED),
    GOOGLE_OAUTH(RateLimitFailureMode.FAIL_CLOSED),
    EMAIL_RESEND(RateLimitFailureMode.FAIL_CLOSED),
    LOGOUT(RateLimitFailureMode.FAIL_OPEN),
    LOGOUT_ALL(RateLimitFailureMode.FAIL_OPEN),
    EMAIL_VERIFY(RateLimitFailureMode.FAIL_OPEN),
    RECIPE_SMART_SEARCH(RateLimitFailureMode.FAIL_OPEN),
    RECIPE_WRITE(RateLimitFailureMode.FAIL_OPEN),
    MEDIA_UPLOAD(RateLimitFailureMode.FAIL_OPEN),
    IMPORT_PREVIEW(RateLimitFailureMode.FAIL_OPEN),
    IMPORT_CONFIRM(RateLimitFailureMode.FAIL_OPEN),
    PROFILE_WRITE(RateLimitFailureMode.FAIL_OPEN),
    INTERACTION_WRITE(RateLimitFailureMode.FAIL_OPEN),
    COMMUNITY_WRITE(RateLimitFailureMode.FAIL_OPEN),
    REPORT_CREATE(RateLimitFailureMode.FAIL_OPEN),
    PLANNER_WRITE(RateLimitFailureMode.FAIL_OPEN);

    private final RateLimitFailureMode failureMode;

    RateLimitOperation(RateLimitFailureMode failureMode) {
        this.failureMode = failureMode;
    }

    public RateLimitFailureMode getFailureMode() {
        return failureMode;
    }
}
