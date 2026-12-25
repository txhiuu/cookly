package com.cookly.auth.entity;

/**
 * Verification token purpose matching PostgreSQL `auth_verification_tokens.token_type`.
 */
public enum VerificationTokenType {
    EMAIL_VERIFICATION,
    PASSWORD_RESET
}
