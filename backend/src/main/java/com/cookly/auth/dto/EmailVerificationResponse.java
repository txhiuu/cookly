package com.cookly.auth.dto;

import java.time.Instant;

/**
 * Confirmation payload returned after consuming a one-time email verification token.
 */
public record EmailVerificationResponse(
        boolean emailVerified,
        Instant emailVerifiedAt
) {
}
