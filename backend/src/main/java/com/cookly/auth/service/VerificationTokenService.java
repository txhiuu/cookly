package com.cookly.auth.service;

import com.cookly.auth.dto.EmailVerificationResponse;
import com.cookly.user.entity.User;

import java.util.UUID;

/**
 * Manages cryptographically random, SHA-256 hashed one-time verification and reset tokens.
 */
public interface VerificationTokenService {

    boolean dispatchEmailVerificationIfReady(User user, boolean honorCooldown);

    EmailVerificationResponse verifyEmail(String rawToken);

    boolean dispatchPasswordResetIfReady(User user, boolean honorCooldown);

    UUID consumePasswordResetToken(String rawToken);

    void invalidateUnusedPasswordResetTokens(UUID userId);
}
