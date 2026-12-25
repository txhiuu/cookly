package com.cookly.auth.bootstrap;

import java.util.UUID;

/**
 * Non-sensitive execution result returned by {@link AdminBootstrapService}.
 */
public record AdminBootstrapResult(
        AdminBootstrapOutcome outcome,
        UUID adminUserId
) {
}
