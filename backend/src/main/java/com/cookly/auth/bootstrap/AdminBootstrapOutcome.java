package com.cookly.auth.bootstrap;

/**
 * Outcome of executing the one-time environment-gated first ADMIN bootstrap routine.
 */
public enum AdminBootstrapOutcome {
    DISABLED,
    CREATED,
    SKIPPED_ADMIN_ALREADY_EXISTS
}
