package com.cookly.auth.service;

/**
 * Verified identity attributes extracted from a cryptographically verified Google ID Token.
 */
public record VerifiedGoogleUser(
        String sub,
        String email,
        boolean emailVerified,
        String fullName,
        String avatarUrl
) {
}
